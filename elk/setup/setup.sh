#!/bin/bash
set -euo pipefail

ES="http://elasticsearch:9200"

req() {
  curl -sS --fail-with-body -X "$1" -u "elastic:${ELASTIC_PASSWORD}" \
    -H "Content-Type: application/json" "${ES}$2" -d "$3" > /dev/null
  echo "OK: $1 $2"
}

# 1. пароль для kibana_system
req POST /_security/user/kibana_system/_password "{\"password\":\"${KIBANA_PASSWORD}\"}"

# 2. роль и пользователь для Filebeat
req PUT /_security/role/filebeat_writer @/setup/filebeat-role.json
req PUT /_security/user/filebeat_writer "{\"password\":\"${FILEBEAT_PASSWORD}\",\"roles\":[\"filebeat_writer\"]}"

# 3. политика хранения и шаблон индекса
req PUT /_ilm/policy/app-logs @/setup/ilm-policy.json
req PUT /_index_template/app-logs @/setup/index-template.json

# 4. первый индекс с алиасом (только если алиаса ещё нет)
code=$(curl -s -o /dev/null -w "%{http_code}" -u "elastic:${ELASTIC_PASSWORD}" "${ES}/_alias/app-logs")
if [ "$code" != "200" ]; then
  req PUT /app-logs-000001 '{"aliases":{"app-logs":{"is_write_index":true}}}'
else
  echo "SKIP: alias app-logs already exists"
fi