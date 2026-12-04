#!/bin/bash
set -euo pipefail

curl -sS --fail-with-body -X POST -u "elastic:${ELASTIC_PASSWORD}" \
  -H "kbn-xsrf: true" -H "Content-Type: application/json" \
  http://kibana:5601/api/saved_objects/_export \
  -d '{"type":"dashboard","includeReferencesDeep":true,"excludeExportDetails":true}' \
  -o /out/dashboard.ndjson

echo "Exported to dashboard.ndjson"