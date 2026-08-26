#!/usr/bin/env bash
#
# MRP 배치 소요 시간을 측정한다. 8/27 성능 개선의 Before 수치를 여기서 낸다.
#
#   ./measure-batch.sh <productionPlanId> <targetFrom> <targetTo> [runs]
#
# 예) ./measure-batch.sh 1 2026-09-01 2026-09-30 3
#
# ── 왜 3회 중간값인가 ────────────────────────────────────────────────────────
# 1회 측정은 JIT 워밍업·PG 버퍼 캐시·백그라운드 프로세스에 좌우된다. 평균은 이상치
# 하나에 끌려가므로 중간값을 쓴다. 첫 회는 버리지 않고 기록한다 — 콜드 스타트도
# 운영에서 실제로 일어나는 상황이고, 개선 후 그 값이 어떻게 변하는지가 정보다.
#
# ── 정직한 Before ──────────────────────────────────────────────────────────
# 여기서 재는 것은 "상식적으로 작성한 첫 구현"이다. 일부러 느리게 만든 코드를
# Before로 삼으면 개선 폭은 커 보이지만 아무것도 증명하지 못한다.

set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080/api/v1}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

PRODUCTION_PLAN_ID="${1:?usage: measure-batch.sh <productionPlanId> <from> <to> [runs]}"
TARGET_FROM="${2:?missing targetFrom (yyyy-MM-dd)}"
TARGET_TO="${3:?missing targetTo (yyyy-MM-dd)}"
RUNS="${4:-3}"

OUT_DIR="${OUT_DIR:-${SCRIPT_DIR}/../build/measurements}"
mkdir -p "$OUT_DIR"
STAMP=$(date +%Y%m%d-%H%M%S)
REPORT="${OUT_DIR}/mrp-${STAMP}.tsv"

for tool in curl jq; do
    command -v "$tool" >/dev/null || { echo "$tool is required" >&2; exit 1; }
done

echo "run	jobExecutionId	mrpPlanId	durationMillis	writeCount	skipCount	resultRows" > "$REPORT"

durations=()

for run in $(seq 1 "$RUNS"); do
    echo "── run ${run}/${RUNS} ──────────────────────────────────────────"

    accepted=$(curl -sf -X POST "${BASE_URL}/mrp/run" \
        -H 'Content-Type: application/json' \
        -d "{\"productionPlanId\":${PRODUCTION_PLAN_ID},
             \"targetFrom\":\"${TARGET_FROM}\",
             \"targetTo\":\"${TARGET_TO}\"}")

    job_execution_id=$(echo "$accepted" | jq -r '.data.jobExecutionId')
    mrp_plan_id=$(echo "$accepted" | jq -r '.data.mrpPlanId')
    echo "accepted: jobExecutionId=${job_execution_id} mrpPlanId=${mrp_plan_id}"

    # 벽시계가 아니라 배치가 스스로 기록한 시간을 쓴다. 접수 지연과 폴링 간격이
    # 섞이면 측정 대상이 흐려진다
    "${SCRIPT_DIR}/wait-job.sh" "$job_execution_id" || {
        echo "run ${run} did not complete — recorded as failure" >&2
        echo "${run}	${job_execution_id}	${mrp_plan_id}	FAILED	-	-	-" >> "$REPORT"
        continue
    }

    detail=$(curl -sf "${BASE_URL}/batch/jobs/${job_execution_id}")
    duration=$(echo "$detail" | jq -r '.data.durationMillis')
    write_count=$(echo "$detail" | jq -r '.data.writeCount')
    skip_count=$(echo "$detail" | jq -r '.data.skipCount')

    result_rows=$(curl -sf "${BASE_URL}/mrp/results?mrpPlanId=${mrp_plan_id}&size=1" \
        | jq -r '.data.size')

    echo "${run}	${job_execution_id}	${mrp_plan_id}	${duration}	${write_count}	${skip_count}	${result_rows}" >> "$REPORT"
    durations+=("$duration")

    echo "duration=${duration}ms write=${write_count} skip=${skip_count}"
done

if [ "${#durations[@]}" -eq 0 ]; then
    echo "every run failed — nothing to summarise" >&2
    exit 1
fi

median=$(printf '%s\n' "${durations[@]}" | sort -n | awk '
    { values[NR] = $1 }
    END {
        if (NR % 2) { print values[(NR + 1) / 2] }
        else { print int((values[NR / 2] + values[NR / 2 + 1]) / 2) }
    }')

echo
echo "════════════════════════════════════════════════════════════"
echo "runs        : ${#durations[@]} / ${RUNS}"
echo "durations   : ${durations[*]} ms"
echo "median      : ${median} ms"
echo "report      : ${REPORT}"
echo "════════════════════════════════════════════════════════════"
