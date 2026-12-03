import os
import sys
import time

import psycopg2
from psycopg2.extras import execute_values
from pymongo import MongoClient
from pymongo.errors import PyMongoError

MONGO_HOST   = os.getenv("MONGODB_HOST", "product-mongo")
MONGO_PORT   = int(os.getenv("MONGODB_PORT", "27017"))
MONGO_DB     = os.environ["MONGODB_DATABASE"]
MONGO_USER   = os.environ["MONGODB_USER"]
MONGO_PASS   = os.environ["MONGODB_PASSWORD"]
MONGO_AUTH   = os.getenv("MONGODB_AUTH_SOURCE", MONGO_DB)

WAIT_TIMEOUT   = int(os.getenv("WAIT_TIMEOUT", "180"))
POLL_SEC       = int(os.getenv("POLL_SEC", "5"))
STABLE_ROUNDS  = int(os.getenv("STABLE_ROUNDS", "3"))
STRICT         = os.getenv("STRICT", "0") == "1"
DRY_RUN        = os.getenv("DRY_RUN", "0") == "1"
DELETE_ORPHANS = os.getenv("DELETE_ORPHANS", "1") == "1"
BATCH_SIZE     = int(os.getenv("BATCH_SIZE", "1000"))


def log(msg):
    print(f"[fix-product-ids] {msg}", flush=True)


def load_mongo_map(products):
    """sku -> product _id (str); conflicts: sku -> {pid, ...}"""
    sku_to_pid, conflicts = {}, {}
    pipeline = [
        {"$unwind": "$variants"},
        {"$match": {"variants.sku": {"$type": "string", "$ne": ""}}},
        {"$project": {"_id": 1, "sku": "$variants.sku"}},
    ]
    for doc in products.aggregate(pipeline, allowDiskUse=True):
        sku, pid = doc["sku"], str(doc["_id"])
        prev = sku_to_pid.get(sku)
        if prev is not None and prev != pid:
            conflicts.setdefault(sku, {prev}).add(pid)
        sku_to_pid[sku] = pid
    return sku_to_pid, conflicts


def classify(rows, sku_to_pid, conflicts):
    updates, already_ok, missing, ambiguous = [], 0, [], []
    for item_id, sku, old_pid in rows:
        if sku in conflicts:
            ambiguous.append((item_id, sku))
        elif sku not in sku_to_pid:
            missing.append((item_id, sku))
        elif sku_to_pid[sku] == old_pid:
            already_ok += 1
        else:
            updates.append((item_id, sku_to_pid[sku]))
    return updates, already_ok, missing, ambiguous


def main():
    products = MongoClient(
        host=MONGO_HOST,
        port=MONGO_PORT,
        username=MONGO_USER,
        password=MONGO_PASS,
        authSource=MONGO_AUTH,
        directConnection=True,
        serverSelectionTimeoutMS=10000,
    )[MONGO_DB]["products"]

    conn = psycopg2.connect()  # PGHOST/PGDATABASE/PGUSER/PGPASSWORD из env
    conn.autocommit = False
    cur = conn.cursor()

    # --- Ожидание: пока число sku в Mongo не стабилизируется ---
    deadline = time.monotonic() + WAIT_TIMEOUT
    prev_count, stable_streak = -1, 0
    while True:
        try:
            sku_to_pid, conflicts = load_mongo_map(products)
        except PyMongoError as e:
            log(f"Mongo пока недоступна ({e.__class__.__name__}), повтор через {POLL_SEC}с")
            if time.monotonic() >= deadline:
                raise
            time.sleep(POLL_SEC)
            continue

        cur.execute("SELECT id, sku, product_id FROM stock_item")
        rows = cur.fetchall()
        updates, ok, missing, ambiguous = classify(rows, sku_to_pid, conflicts)
        log(f"stock_item={len(rows)}, mongo sku={len(sku_to_pid)}, "
            f"к обновлению={len(updates)}, верных={ok}, "
            f"сирот={len(missing)}, неоднозначных={len(ambiguous)}")

        count = len(sku_to_pid)
        stable_streak = stable_streak + 1 if (count > 0 and count == prev_count) else 0
        prev_count = count

        if stable_streak >= STABLE_ROUNDS or time.monotonic() >= deadline:
            break
        log(f"Ждём стабилизации данных в Mongo ({stable_streak}/{STABLE_ROUNDS}), повтор через {POLL_SEC}с")
        conn.rollback()
        time.sleep(POLL_SEC)

    # --- Защита: пустая Mongo = ничего не трогаем ---
    if not sku_to_pid:
        log("ОШИБКА: в Mongo нет ни одного sku, изменений не делаю")
        cur.close()
        conn.close()
        return 1

    if not rows:
        log("stock_item пуста, делать нечего")
        cur.close()
        conn.close()
        return 0

    for item_id, sku in missing:
        log(f"ORPHAN sku нет в Mongo: stock_item.id={item_id} sku={sku}")
    for item_id, sku in ambiguous:
        log(f"WARN sku в нескольких продуктах (пропущен): stock_item.id={item_id} sku={sku}")

    orphan_ids = [item_id for item_id, _ in missing] if DELETE_ORPHANS else []

    if DRY_RUN:
        log(f"DRY_RUN=1: обновил бы {len(updates)}, удалил бы {len(orphan_ids)}. Изменения не записаны")
    elif not updates and not orphan_ids:
        log("Менять нечего")
    else:
        try:
            # Обновление product_id
            upd_total = 0
            for i in range(0, len(updates), BATCH_SIZE):
                batch = updates[i:i + BATCH_SIZE]
                execute_values(
                    cur,
                    """
                    UPDATE stock_item s
                    SET product_id = v.pid,
                        version    = s.version + 1,
                        updated_at = now()
                    FROM (VALUES %s) AS v(id, pid)
                    WHERE s.id = v.id
                    """,
                    batch,
                    template="(%s::bigint, %s::varchar)",
                    page_size=len(batch),  # один запрос на пачку, иначе rowcount только по последней странице
                )
                upd_total += cur.rowcount
            if upd_total != len(updates):
                raise RuntimeError(f"Ожидали обновить {len(updates)}, обновлено {upd_total}")

            # Удаление сирот
            del_total = 0
            if orphan_ids:
                cur.execute("DELETE FROM stock_item WHERE id = ANY(%s)", (orphan_ids,))
                del_total = cur.rowcount
                if del_total != len(orphan_ids):
                    raise RuntimeError(f"Ожидали удалить {len(orphan_ids)}, удалено {del_total}")

            conn.commit()
            log(f"Готово: обновлено {upd_total}, удалено {del_total}")
        except Exception:
            conn.rollback()
            log("Ошибка, транзакция откатена, данные не изменены")
            raise

    cur.close()
    conn.close()
    unresolved = ambiguous + (missing if not DELETE_ORPHANS else [])
    return 1 if (STRICT and unresolved) else 0


if __name__ == "__main__":
    sys.exit(main())