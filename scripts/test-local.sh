#!/usr/bin/env bash
# Use an isolated throwaway PostgreSQL cluster and credentials. Requires PostgreSQL 17+,
# Maven, JDK 21, Python 3, curl and openssl. Run as a normal (non-root) user.
set -euo pipefail
root=$(cd "$(dirname "$0")/..";pwd)
cd "$root"
if command -v pg_config >/dev/null; then export PATH="$(pg_config --bindir):$PATH"; fi
export PGHOST=127.0.0.1 PGUSER=qor_test_owner PGDATABASE=qor_test
export PGPORT=${QOR_TEST_PGPORT:-55532} PORT=${QOR_TEST_PORT:-18082}
export SERVER_ADDRESS=127.0.0.1 COOKIE_SECURE=false QOR_DISPOSABLE_TEST=1
export DB_URL="jdbc:postgresql://127.0.0.1:$PGPORT/$PGDATABASE"
unset PGHOSTADDR PGSERVICE PGSERVICEFILE PGOPTIONS PGPASSFILE PGPASSWORD
work=$(mktemp -d); chmod 700 "$work"
export BACKUP_DIR="$work/backups"
for key in DB_APP_PASSWORD DB_MANAGER_PASSWORD DB_WAREHOUSE_PASSWORD DB_BACKUP_PASSWORD MANAGER_INIT_PASSWORD WAREHOUSE_INIT_PASSWORD;do
  printf -v "$key" '%s' "$(openssl rand -hex 24)"; export "$key"
done
mvn -B -ntp clean verify
init_options=()
if [[ -n ${PGSHAREDIR:-} ]];then init_options+=(-L "$PGSHAREDIR");fi
initdb "${init_options[@]}" -D "$work/pg" -U "$PGUSER" -A trust --encoding=UTF8 --no-locale >/dev/null
pg_ctl -D "$work/pg" -l "$work/postgres.log" -o "-c unix_socket_directories='' -p $PGPORT -c listen_addresses=127.0.0.1" start
app_pid=''
cleanup(){
 if [[ -n "$app_pid" ]];then kill "$app_pid" 2>/dev/null || true;wait "$app_pid" 2>/dev/null || true;fi
 pg_ctl -D "$work/pg" -m fast stop >/dev/null || true
 rm -rf -- "$work"
}
trap cleanup EXIT
createdb "$PGDATABASE"
psql -Xq -f db/local_roles.sql
psql -Xq -f db/new.sql
psql -Xq -f db/upgrade.sql
# Make two closed days available for the scheduled-report catch-up test.
psql -Xq -c "UPDATE qor_migrations SET applied_at=now()-interval '2 days' WHERE version=3"
java -jar target/qor-mobile-2.0.0.jar >"$work/server.log" 2>&1 & app_pid=$!
for i in {1..120};do
 if ! kill -0 "$app_pid" 2>/dev/null;then cat "$work/server.log";exit 1;fi
 if curl --noproxy '*' -sf "http://127.0.0.1:$PORT/api/ready" >/dev/null;then break;fi
 sleep .5
done
python3 tests/acceptance.py
python3 tests/postgres.py
python3 tests/upgrade.py
if [[ ${QOR_BROWSER_TEST:-0} == 1 ]];then python3 tests/browser.py;fi
