#!/bin/bash
set -euo pipefail

KB="http://kibana:5601"

echo "Waiting for Kibana..."
until [ "$(curl -s -o /dev/null -w '%{http_code}' -u "elastic:${ELASTIC_PASSWORD}" "${KB}/api/status")" = "200" ]; do
  sleep 5
done

req() {
  code=$(curl -sS -o /tmp/resp.json -w '%{http_code}' -X POST \
    -u "elastic:${ELASTIC_PASSWORD}" \
    -H "kbn-xsrf: true" -H "Content-Type: application/json" \
    "${KB}$1" -d "@$2")
  if [ "${code}" -ge 400 ]; then
    echo "FAIL (${code}): $1"
    cat /tmp/resp.json
    echo
    exit 1
  fi
  echo "OK: $1"
}

req /api/data_views/data_view /setup/kibana/data-view.json
req "/api/saved_objects/search/app-logs-table?overwrite=true" /setup/kibana/saved-search.json
req "/api/saved_objects/search/app-errors-table?overwrite=true" /setup/kibana/saved-search-errors.json

code=$(curl -sS -o /tmp/resp.json -w '%{http_code}' -X POST \
  -u "elastic:${ELASTIC_PASSWORD}" -H "kbn-xsrf: true" \
  "${KB}/api/saved_objects/_import?overwrite=true" \
  -F file=@/setup/kibana/dashboard.ndjson)
if [ "${code}" -ge 400 ]; then
  echo "FAIL (${code}): dashboard import"; cat /tmp/resp.json; echo; exit 1
fi
echo "OK: dashboard import"

post() {  # путь, файл, [код, который считать нормой]
  code=$(curl -sS -o /tmp/resp.json -w '%{http_code}' -X POST \
    -u "elastic:${ELASTIC_PASSWORD}" -H "kbn-xsrf: true" \
    -H "Content-Type: application/json" "${KB}$1" -d "@$2")
  if [ "${code}" -ge 400 ] && [ "${code}" != "${3:-}" ]; then
    echo "FAIL (${code}): $1"; cat /tmp/resp.json; echo; exit 1
  fi
  echo "OK (${code}): $1"
}


# коннекторы: 409 значит, что уже существует
post /api/actions/connector/server-log /setup/kibana/connector-server-log.json 409
post /api/actions/connector/alerts-index /setup/kibana/connector-index.json 409


# правило пересоздаём, чтобы правки в JSON применялись
curl -s -o /dev/null -X DELETE -u "elastic:${ELASTIC_PASSWORD}" \
  -H "kbn-xsrf: true" "${KB}/api/alerting/rule/errors-spike"
post /api/alerting/rule/errors-spike /setup/kibana/rule-errors.json


curl -s -o /dev/null -X DELETE -u "elastic:${ELASTIC_PASSWORD}" \
  -H "kbn-xsrf: true" "${KB}/api/alerting/rule/dlt-published"
post /api/alerting/rule/dlt-published /setup/kibana/rule-dlt.json