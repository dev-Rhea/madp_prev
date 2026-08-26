#!/usr/bin/env bash
#
# 배치가 끝날 때까지 기다린다.
#
#   ./wait-job.sh <jobExecutionId> [timeoutSeconds]
#
# 종료 코드로 결과를 알린다 — 측정 스크립트가 이 값으로 성공/실패를 가른다.
#   0  COMPLETED
#   1  FAILED / STOPPED / UNKNOWN
#   2  타임아웃
#
# COMPLETED_WITH_ERROR가 없는 이유: 그건 mrp_plan.status이지 배치 상태가 아니다.
# Spring Batch는 COMPLETED로 끝나고, 결손 여부는 mrp_exception이 말한다.

set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080/api/v1}"
JOB_EXECUTION_ID="${1:?usage: wait-job.sh <jobExecutionId> [timeoutSeconds]}"
TIMEOUT="${2:-1800}"
POLL_INTERVAL="${POLL_INTERVAL:-2}"

started_at=$(date +%s)

while :; do
    body=$(curl -sf "${BASE_URL}/batch/jobs/${JOB_EXECUTION_ID}") || {
        echo "cannot reach ${BASE_URL} — is the app running?" >&2
        exit 1
    }

    status=$(echo "$body" | jq -r '.data.status')

    case "$status" in
        COMPLETED)
            echo "$body" | jq -r '
                "COMPLETED in \(.data.durationMillis)ms " +
                "(write=\(.data.writeCount) skip=\(.data.skipCount))"'
            exit 0
            ;;
        FAILED|STOPPED|ABANDONED|UNKNOWN)
            echo "batch ended as ${status}" >&2
            echo "$body" | jq -r '.data.failures[]?' >&2
            exit 1
            ;;
    esac

    elapsed=$(( $(date +%s) - started_at ))
    if [ "$elapsed" -ge "$TIMEOUT" ]; then
        echo "timed out after ${TIMEOUT}s (last status: ${status})" >&2
        exit 2
    fi

    sleep "$POLL_INTERVAL"
done
