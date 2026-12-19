#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
echo "Running API Rate Limit Smoke Test against $BASE_URL..."

for i in $(seq 1 11); do
  STATUS=$(curl -s -o /dev/null -w "%{http_code}" \
    -X POST "$BASE_URL/login" \
    -H "Content-Type: application/json" \
    -H "X-Forwarded-For: 10.99.99.2" \
    -d '{"username":"ci_probe","password":"wrong"}')

  echo "Attempt $i -> HTTP $STATUS"

  if [ "$i" -le 10 ] && [ "$STATUS" -eq 429 ]; then
    echo "FAIL: Blocked too early on attempt $i"
    exit 1
  fi

  if [ "$i" -eq 11 ] && [ "$STATUS" -ne 429 ]; then
    echo "FAIL: Expected HTTP 429 on attempt 11, got HTTP $STATUS"
    exit 1
  fi
done

echo "PASS: Rate limiter blocked the 11th request with HTTP 429!"