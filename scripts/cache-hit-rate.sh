#!/usr/bin/env bash
#
# Redis 캐시 히트율 측정.
#
#   ./cache-hit-rate.sh                     현재 값 출력
#   ./cache-hit-rate.sh --reset-hint        재측정 방법 안내
#
# ── Cold와 Warm을 둘 다 재야 하는 이유 ──────────────────────────────────────
# Warm 히트율만 보여주면 "두 번째부터 빠른 건 당연하지 않느냐"는 반문에 답할 수
# 없다. Cold(첫 요청, 전부 miss)와 Warm(반복 요청)을 나란히 놓아야 캐시가
# 무엇을 바꿨는지가 드러난다.
#
# ── 통계가 켜져 있어야 한다 ────────────────────────────────────────────────
# RedisCacheConfig가 enableStatistics()를 부르지 않으면 이 스크립트는 전부 0을
# 출력한다. 캐시가 안 도는 것이 아니라 세지 않는 것이다.

set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
ACTUATOR="${BASE_URL}/actuator/metrics"

command -v jq >/dev/null || { echo "jq is required" >&2; exit 1; }

if [ "${1:-}" = "--reset-hint" ]; then
    cat <<'HINT'
카운터는 애플리케이션 메모리에 있다. 리셋 방법은 재시작뿐이다.

  Cold 측정
    1. 앱 재시작 (카운터 0)
    2. redis-cli FLUSHDB          ← 이전 실행의 캐시가 남아 있으면 Cold가 아니다
    3. 대상 API를 한 번씩 호출
    4. ./cache-hit-rate.sh

  Warm 측정
    5. 같은 API를 여러 번(예: 20회) 호출
    6. ./cache-hit-rate.sh

Cold에서 히트율이 0%가 아니면 캐시가 비워지지 않은 것이다.
HINT
    exit 0
fi

metric() {
    local name="$1" tag="$2"
    curl -sf "${ACTUATOR}/${name}?tag=${tag}" 2>/dev/null \
        | jq -r '.measurements[] | select(.statistic=="COUNT") | .value' 2>/dev/null \
        || echo 0
}

caches=$(curl -sf "${ACTUATOR}/cache.gets" \
    | jq -r '.availableTags[] | select(.tag=="cache") | .values[]' 2>/dev/null || true)

if [ -z "$caches" ]; then
    echo "no cache metrics found." >&2
    echo "  - actuator에 metrics 엔드포인트가 열려 있는지" >&2
    echo "  - RedisCacheConfig가 enableStatistics()를 부르는지" >&2
    echo "  - 캐시가 startup에 생성되는지 (지연 생성되면 바인딩되지 않는다)" >&2
    exit 1
fi

printf '%-24s %10s %10s %10s %9s\n' CACHE HIT MISS TOTAL 'HIT RATE'
printf '%.0s─' {1..68}; echo

total_hit=0
total_miss=0

for cache in $caches; do
    hit=$(metric "cache.gets" "cache:${cache}&tag=result:hit")
    miss=$(metric "cache.gets" "cache:${cache}&tag=result:miss")

    hit=${hit%.*}; miss=${miss%.*}
    hit=${hit:-0}; miss=${miss:-0}
    sum=$((hit + miss))

    if [ "$sum" -gt 0 ]; then
        rate=$(awk "BEGIN { printf \"%.1f\", ${hit} * 100 / ${sum} }")
    else
        rate="—"
    fi

    printf '%-24s %10d %10d %10d %8s%%\n' "$cache" "$hit" "$miss" "$sum" "$rate"
    total_hit=$((total_hit + hit))
    total_miss=$((total_miss + miss))
done

printf '%.0s─' {1..68}; echo

overall=$((total_hit + total_miss))
if [ "$overall" -eq 0 ]; then
    echo "조회가 한 번도 일어나지 않았다. 대상 API를 먼저 호출할 것."
    exit 0
fi

rate=$(awk "BEGIN { printf \"%.1f\", ${total_hit} * 100 / ${overall} }")
printf '%-24s %10d %10d %10d %8s%%\n' TOTAL "$total_hit" "$total_miss" "$overall" "$rate"

# 목표는 운영 런북의 90%. Cold 측정에서는 당연히 미달이므로 판정하지 않는다
echo
awk "BEGIN {
    if ($rate >= 90) print \"목표(90%) 달성 — Warm 측정이라면 근거로 쓸 수 있다\";
    else print \"목표(90%) 미달. Cold 측정이면 정상이다 — Warm으로 다시 잴 것\";
}"
