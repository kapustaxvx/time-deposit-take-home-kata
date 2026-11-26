#!/usr/bin/env bash
# Times both endpoints against the running application (README, "Scalability (measured)"). Needs docker compose (for psql) and curl.
#
#   perf/measure.sh [post|get|all] [base-url]
#
# post: resets this month's run, then times one full balance update.
# get:  times the first page, a deep page and a walk through all deposits with limit=1000.
# Run from java/ so docker compose finds docker-compose.yml.
set -euo pipefail

MODE=${1:-all}
BASE_URL=${2:-http://localhost:8080}
PAGE=1000

psql() {
    docker compose exec -T postgres psql -U time_deposit -d time_deposit -tAq -c "$1"
}

# A second update in the same month is a no-op by design, so each measurement starts from a fresh run row.
reset_run() {
    psql "DELETE FROM balance_update_runs"
    psql "VACUUM ANALYZE time_deposits" >/dev/null
}

seconds() {
    curl -s -o /dev/null -w '%{time_total}' "$@"
}

measure_post() {
    reset_run
    local result
    result=$(curl -s -o /dev/null -w '%{http_code} %{time_total}' -X POST "$BASE_URL/time-deposits/balance-updates")
    echo "post status=${result%% *} seconds=${result#* } deposits=$(psql 'SELECT count(*) FROM time_deposits')"
}

measure_get() {
    local max deep
    max=$(psql "SELECT max(id) FROM time_deposits")
    deep=$((max - PAGE))
    echo "get first limit=100 seconds=$(seconds "$BASE_URL/time-deposits")"
    echo "get first limit=$PAGE seconds=$(seconds "$BASE_URL/time-deposits?limit=$PAGE")"
    echo "get deep afterId=$deep limit=$PAGE seconds=$(seconds "$BASE_URL/time-deposits?afterId=$deep&limit=$PAGE")"

    local after=0 pages=0 items=0 body last count start end times=""
    start=$(date +%s)
    while :; do
        body=$(curl -s -w '\n%{time_total}' "$BASE_URL/time-deposits?afterId=$after&limit=$PAGE")
        times+="${body##*$'\n'} "
        body=${body%$'\n'*}
        # Deposit ids are the "id" fields followed by "planType"; withdrawal ids are not.
        # grep finds nothing on the empty last page; with pipefail that must not end the script.
        count=$({ grep -o '"id":[0-9]*,"planType"' <<<"$body" || true; } | wc -l | tr -d ' ')
        pages=$((pages + 1))
        items=$((items + count))
        [ "$count" -lt "$PAGE" ] && break
        last=$(grep -o '"id":[0-9]*,"planType"' <<<"$body" | tail -1 | tr -dc '0-9')
        after=$last
    done
    end=$(date +%s)
    # http_seconds is the sum of the requests' own times; wall time also includes this script's parsing.
    echo "get walk pages=$pages deposits=$items wall_seconds=$((end - start))" \
        "http_seconds=$(tr ' ' '\n' <<<"$times" | awk '{ s += $1 } END { printf "%.1f", s }')"
}

case "$MODE" in
    post) measure_post ;;
    get) measure_get ;;
    all) measure_post; measure_get ;;
    *) echo "usage: $0 [post|get|all] [base-url]" >&2; exit 2 ;;
esac
