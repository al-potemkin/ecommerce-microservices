// Запускается entrypoint-ом контейнера mongo из /docker-entrypoint-initdb.d/
// (cwd там не гарантирован, поэтому путь к JSON абсолютный).
const DATA_FILE = "/docker-entrypoint-initdb.d/parhumes.json";

const productsDb = db.getSiblingDB("products");

const fs = require("fs");
const perfumes = JSON.parse(fs.readFileSync(DATA_FILE, "utf8"));

// В parhumes.json: MALE / FEMALE / UNISEX, в старом сиде: MEN / WOMEN / UNISEX.
// Если в приложении enum другой - поправь здесь.
const GENDER_MAP = { MALE: "MEN", FEMALE: "WOMEN", UNISEX: "UNISEX" };

const VOLUMES = [30, 50, 75, 100, 150];

// Примерная цена за 1 мл по бренду (ниша дороже дизайнерских)
const PRICE_PER_ML = {
    "Tom Ford": 4.5,
    "By Kilian": 5.5,
    "Zoologist Perfumes": 3.0,
    "Floraïku": 3.5,
    "Mancera": 2.5,
    "Montale": 2.3,
    "Guerlain": 3.2,
    "Dior": 2.8,
    "Hermès": 2.8,
    "Jean Paul Gaultier": 1.6,
    "Trussardi": 1.2
};
const DEFAULT_PER_ML = 2.0;

// Чем больше флакон, тем дешевле мл
const VOLUME_DISCOUNT = { 30: 1.25, 50: 1.1, 75: 1.0, 100: 0.92, 150: 0.85 };

// Доля вариантов, которых нет в наличии
const OUT_OF_STOCK_RATE = 0.2;

const pick = a => a[Math.floor(Math.random() * a.length)];

const slug = s => s
    .normalize("NFD").replace(/[\u0300-\u036f]/g, "") // убрать диакритику (è, ï ...)
    .replace(/[^A-Za-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .toUpperCase();

function makePrice(brand, volume) {
    const base = PRICE_PER_ML[brand] ?? DEFAULT_PER_ML;
    const jitter = 0.9 + Math.random() * 0.2; // +-10%
    const raw = volume * base * VOLUME_DISCOUNT[volume] * jitter;
    return Math.round(raw) - 0.01; // красивые цены вида 129.99
}

function makeVariants(p) {
    let vols = VOLUMES.filter(() => Math.random() < 0.6);
    if (vols.length === 0) vols = [pick(VOLUMES)];
    return vols.map(v => ({
        sku: slug(p.brand) + "_" + slug(p.name) + "_" + v,
        volumeMl: v,
        price: NumberDecimal(makePrice(p.brand, v).toFixed(2)),
        active: true,
        inStock: Math.random() >= OUT_OF_STOCK_RATE
    }));
}

const now = Date.now();
const docs = perfumes.map(p => ({
    name: p.name,
    brand: p.brand,
    description: p.description,
    gender: GENDER_MAP[p.gender] ?? p.gender,
    scentFamilies: p.scentFamilies,
    mainImage: p.mainImage,
    gallery: p.gallery ?? [],
    variants: makeVariants(p),
    active: true,
    createdAt: new Date(now - Math.floor(Math.random() * 365 * 24 * 3600 * 1000)),
    updatedAt: new Date(),
    version: NumberLong(0)
}));

// Удаляем данные старого сида ("description": "seed"), чтобы не мешали
const removed = productsDb.products.deleteMany({ description: "seed" });
print("removed old seed docs: " + removed.deletedCount);

productsDb.products.insertMany(docs);
print("inserted " + docs.length);