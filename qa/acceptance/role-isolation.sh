#!/usr/bin/env bash
# #157, #170 installed check: PostgreSQL, separate metadata connection, role changes in the editor session. Disposable containers
# sqlghost-iso-170*, synthetic data. Needs the isolated.sh inputs (DBEAVER_TGZ, QA_LINUX_JDK, drivers).
#   role-isolation.sh <plugin-p2.zip>
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
ZIP=$1 PG=sqlghost-iso-170pg NAME=170role
cleanup() { docker rm -f "sqlghost-iso-$NAME" "$PG" >/dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup
docker network inspect sqlghost-iso >/dev/null 2>&1 || docker network create --internal --label dev.sqlghost.test=1 sqlghost-iso >/dev/null
docker run -d --name "$PG" --label dev.sqlghost.test=1 --network sqlghost-iso -e POSTGRES_USER=sqlghost \
  -e POSTGRES_DB=sqlghost_acceptance -e POSTGRES_HOST_AUTH_METHOD=trust postgres:16-alpine >/dev/null
sql() { docker exec -i "$PG" psql -q -X -At -v ON_ERROR_STOP=1 -U sqlghost -d sqlghost_acceptance "$@"; }
for _ in $(seq 60); do sql -c 'select 1' >/dev/null 2>&1 && break; sleep 1; done
sleep 2
sql <"$REPO/qa/acceptance/postgres-fixture.sql" >/dev/null
sql -c "CREATE ROLE sg_restricted NOLOGIN; GRANT USAGE ON SCHEMA sales TO sg_restricted;
  CREATE TABLE sales.idx_role_probe (zz_role_marker int)"
ISOLATED_PG_HOST=$PG bash "$REPO/qa/isolated/isolated.sh" up "$NAME" "$ZIP" </dev/null
status=0
bash "$REPO/qa/isolated/isolated.sh" probe "$NAME" /probes/IsolatedAcceptanceProbe.java 5005 role || status=$?
echo "Server sessions (a separate metadata connection must be listed):"
sql -c "SELECT application_name FROM pg_stat_activity WHERE datname = 'sqlghost_acceptance' AND pid <> pg_backend_pid()"
exit $status
