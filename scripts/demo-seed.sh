#!/usr/bin/env bash
#
# 시연용 데이터 적재.
#
#   ./demo-seed.sh
#   PGDATABASE=madp PGUSER=postgres ./demo-seed.sh
#
# 손으로 짠 4품목 BOM을 넣는다. 더미 시더(10만 품목)와 달리 **데모에서 짚어 보일 수
# 있는 숫자**가 나오도록 만들어진 데이터다 — 무작위 BOM에서는 1,600이 나오지 않는다.
#
# 여러 번 돌려도 된다. 시연 데이터를 먼저 지우고 다시 넣는다.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

export PGDATABASE="${PGDATABASE:-madp}"
export PGHOST="${PGHOST:-localhost}"
export PGPORT="${PGPORT:-5432}"

command -v psql >/dev/null || { echo "psql is required" >&2; exit 1; }

echo "seeding demo data into ${PGDATABASE}@${PGHOST}:${PGPORT}"
psql -v ON_ERROR_STOP=1 -f "${SCRIPT_DIR}/demo-seed.sql"

echo
echo "다음 단계:"
echo "  1. 앱 기동 후 수요계획 → 생산계획 확정"
echo "  2. POST /api/v1/mrp/run"
echo "  3. docs/demo-scenario.md 의 리허설 체크리스트 확인"
