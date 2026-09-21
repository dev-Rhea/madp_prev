#!/usr/bin/env bash
#
# 모놀리식 DB의 master_db 데이터를 master-service 전용 DB로 옮긴다. 한 번만 쓴다.
#
#   SOURCE_DB=madp TARGET_DB=madp_master ./split-master-db.sh
#
# ── 순서 ──────────────────────────────────────────────────────────────────
#   1. master에 쓰는 것을 모두 멈춘다 (모놀리식·master-service 중지).
#      옮기는 동안 들어온 변경은 대상에 없다
#   2. 대상 DB를 만들고 master-service를 한 번 띄웠다 내린다.
#      스키마는 Flyway(db/master)가 만든다 — 이 스크립트는 데이터만 옮긴다.
#      이력을 스크립트가 흉내 내면 Flyway가 보는 것과 실제가 갈라진다
#   3. 이 스크립트. 대상 테이블이 비어 있어야 한다 (두 번 돌려 중복되지 않게)
#   4. master-service를 띄우고, 모놀리식은 madp.master.remote=true로 띄운다.
#      각 Read-Model의 /reconcile이 inSync인지 본다
#
# 원본의 master_db는 지우지 않는다. remote 모드의 모놀리식은 그것을 읽지 않는다
# (엔티티·저장소가 스캔에서 빠진다). 되돌릴 때 필요하다 — 다만 옮긴 뒤 master-service에서
# 일어난 변경은 거기에 없다.

set -euo pipefail

SOURCE_DB="${SOURCE_DB:-madp}"
TARGET_DB="${TARGET_DB:-madp_master}"
export PGHOST="${PGHOST:-localhost}"
export PGPORT="${PGPORT:-5432}"
export PGUSER="${PGUSER:-madp}"

command -v pg_dump >/dev/null || { echo "pg_dump is required" >&2; exit 1; }

q() { psql -X -v ON_ERROR_STOP=1 -tA -d "$1" -c "$2"; }

TABLES=$(q "$SOURCE_DB" "SELECT tablename FROM pg_tables
                         WHERE schemaname = 'master_db' AND tablename <> 'flyway_schema_history'
                         ORDER BY tablename")

if [ "$(q "$TARGET_DB" "SELECT to_regclass('master_db.flyway_schema_history') IS NOT NULL")" != "t" ]; then
  echo "${TARGET_DB}에 master_db 이력이 없다 — master-service를 먼저 한 번 띄워 스키마를 만든다" >&2
  exit 1
fi

for t in $TABLES; do
  n=$(q "$TARGET_DB" "SELECT count(*) FROM master_db.${t}")
  if [ "$n" != "0" ]; then
    echo "${TARGET_DB}.master_db.${t}에 이미 ${n}행이 있다 — 비어 있는 대상에만 옮긴다" >&2
    exit 1
  fi
done

echo "copying master_db: ${SOURCE_DB} -> ${TARGET_DB} @ ${PGHOST}:${PGPORT}"
# --data-only는 identity 시퀀스의 현재 값(setval)도 함께 싣는다 — 옮긴 뒤 새 행의 ID가
# 기존 ID와 겹치지 않는다
pg_dump --data-only --schema=master_db --exclude-table=master_db.flyway_schema_history \
    --no-owner --no-privileges -d "$SOURCE_DB" \
  | psql -X -q -v ON_ERROR_STOP=1 -d "$TARGET_DB" >/dev/null

echo
printf '%-22s %10s %10s  %s\n' table source target checksum
failed=0
for t in $TABLES; do
  digest="SELECT count(*) || ' ' || coalesce(md5(string_agg(x::text, '|' ORDER BY x::text)), '-')
          FROM master_db.${t} x"
  read -r sn sd <<<"$(q "$SOURCE_DB" "$digest")"
  read -r tn td <<<"$(q "$TARGET_DB" "$digest")"
  if [ "$sn" = "$tn" ] && [ "$sd" = "$td" ]; then ok=same; else ok=DIFFERENT; failed=1; fi
  printf '%-22s %10s %10s  %s\n' "$t" "$sn" "$tn" "$ok"
done

# identity가 원본과 같은 자리에서 이어지는지 — 다르면 다음 insert가 PK 충돌을 낸다
for t in $TABLES; do
  seq=$(q "$TARGET_DB" "SELECT pg_get_serial_sequence('master_db.${t}', a.attname)
                        FROM pg_attribute a
                        WHERE a.attrelid = 'master_db.${t}'::regclass AND a.attidentity <> ''")
  [ -z "$seq" ] && continue
  s=$(q "$SOURCE_DB" "SELECT last_value FROM ${seq}")
  d=$(q "$TARGET_DB" "SELECT last_value FROM ${seq}")
  if [ "$s" != "$d" ]; then
    echo "identity ${seq}: source ${s}, target ${d}" >&2
    failed=1
  fi
done

if [ "$failed" = "1" ]; then
  echo "검증 실패 — 대상 DB를 버리고 원인을 본다" >&2
  exit 1
fi
echo
echo "done. 다음: master-service 기동 → 모놀리식 madp.master.remote=true → 각 /read-model/reconcile"
