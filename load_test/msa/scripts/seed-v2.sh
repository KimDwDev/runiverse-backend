#!/usr/bin/env bash
# 테스트 서버에서 실행 — 합친 회차 규모만큼 러너 방과 보기 사용자를 테스트 RDS에 넣는다.
# 사용: RDS_HOST=<엔드포인트> ./seed-v2.sh <run_id> <rooms> <probe_rooms> <viewers>
#   rooms는 끝내기 방을 포함한 러너 방 수(k6 ROOMS), probe_rooms · viewers는 k6 PROBE_ROOMS · VIEWERS와 같아야 한다.
# 회차마다 cleanup-v2.sql로 먼저 지운다(PREREG 「실행 규칙」 14) — 이 스크립트는 지우지 않는다.
# 비밀번호는 ~/.pgpass(host:5432:runiverse:admin_dev:<비밀번호>, chmod 600)에서 읽는다.
set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SQL_DIR="$(dirname "${SCRIPT_DIR}")/sql"

if [ $# -ne 4 ]; then
  echo "사용: RDS_HOST=<엔드포인트> $0 <run_id> <rooms> <probe_rooms> <viewers>" >&2
  exit 1
fi
: "${RDS_HOST:?RDS_HOST(테스트 RDS 엔드포인트)를 지정하세요}"
RUN_ID="$1"
ROOMS="$2"
PROBE_ROOMS="$3"
VIEWERS="$4"

if [ ! -f "${HOME}/.pgpass" ]; then
  echo "~/.pgpass가 없습니다 — RUNBOOK의 준비 단계를 먼저 하세요" >&2
  exit 1
fi

echo "시드: run_id=${RUN_ID} rooms=${ROOMS} probe_rooms=${PROBE_ROOMS} runners=$(((ROOMS + PROBE_ROOMS) * 4)) viewers=${VIEWERS}"
sudo docker run --rm \
  -v "${SQL_DIR}:/sql:ro" \
  -v "${HOME}/.pgpass:/root/.pgpass:ro" \
  postgres:16-alpine \
  psql "host=${RDS_HOST} port=5432 user=admin_dev dbname=runiverse sslmode=require" \
  -v run_id="${RUN_ID}" -v rooms="${ROOMS}" -v probe_rooms="${PROBE_ROOMS}" -v viewers="${VIEWERS}" \
  -f /sql/seed-v2.sql
