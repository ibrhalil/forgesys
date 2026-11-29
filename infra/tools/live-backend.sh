#!/usr/bin/env bash
# K-66 last resort: run this machine's backend against the SERVER's PostgreSQL + Redis, for a bug
# that cannot be reproduced locally. FULL connection — startup migrations and every write go to
# live data. The server's DB password and pepper travel over SSH into this process's environment
# only (never written to disk). Platform admin bootstrap is off, mail is only logged (a blank SPRING_MAIL_PASSWORD beats the local mail password file).
#
#   LIVE_SSH=user@server       in the root .env (or the shell); the user must be able to run docker
#   infra/tools/live-backend.sh
#
# Then: frontend `npm run dev` (http://<tenant>.localhost:3000), debugger on localhost:5006
# (IntelliJ "LiveBackendDebug"). Ctrl+C stops the backend and closes the tunnel.
set -euo pipefail
cd "$(dirname "$0")/../.."

JAR=backend/target/forgesys-backend.jar
DB_PORT=15432
REDIS_PORT=16379
DEBUG_PORT=5006

die() { echo "live-backend: $*" >&2; exit 1; }

LIVE_SSH="${LIVE_SSH:-$( [ -f .env ] && sed -n 's/^LIVE_SSH=//p' .env | tail -1 || true)}"
[ -n "$LIVE_SSH" ] || die "set LIVE_SSH=user@server in .env"
[ -f "$JAR" ] || die "$JAR missing — build the deployed version first (IntelliJ: No Test Build)"
for port in 8080 "$DB_PORT" "$REDIS_PORT" "$DEBUG_PORT"; do
    ! nc -z localhost "$port" 2>/dev/null || die "port $port is in use (IDE backend still running?)"
done

cat <<EOF

  LIVE DATA: the backend on this machine will use the database and Redis of
    $LIVE_SSH
  Startup migrations and every write go to production. Run the code the server runs
  (git checkout <deployed commit> + build) — newer migrations would be applied to live data.

EOF
read -r -p "Type the server ($LIVE_SSH) to continue: " answer
[ "$answer" = "$LIVE_SSH" ] || die "not confirmed"

# One SSH round trip: DB name, DB user, DB password, pepper — read by the app container, which
# owns infra/secrets (no sudo needed).
{ read -r db_name; read -r db_user; read -r db_password; read -r pepper; } < <(
    ssh "$LIVE_SSH" 'docker exec forgesys-db printenv POSTGRES_DB POSTGRES_USER &&
        docker exec forgesys-app cat /run/secrets/forgesys/spring/datasource/password && echo &&
        docker exec forgesys-app cat /run/secrets/forgesys/forgesys/security/password-pepper && echo'
) || die "could not read the server's settings over SSH"
[ -n "$db_password" ] && [ -n "$pepper" ] || die "empty secret from the server"

# DB + Redis listen on the server's 127.0.0.1 only (docker-compose.yml) — reachable through SSH.
ssh -N -o ExitOnForwardFailure=yes \
    -L "127.0.0.1:$DB_PORT:127.0.0.1:5432" -L "127.0.0.1:$REDIS_PORT:127.0.0.1:6379" "$LIVE_SSH" &
tunnel=$!
trap 'kill "$tunnel" 2>/dev/null || true' EXIT
for _ in $(seq 1 20); do nc -z localhost "$DB_PORT" 2>/dev/null && break; sleep 0.5; done
nc -z localhost "$DB_PORT" 2>/dev/null || die "SSH tunnel did not come up"

echo "live-backend: http://localhost:8080 on $LIVE_SSH data — debugger: localhost:$DEBUG_PORT, log: infra/logs/live.log"
SPRING_PROFILES_ACTIVE=dev \
SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:$DB_PORT/$db_name" \
SPRING_DATASOURCE_USERNAME="$db_user" \
SPRING_DATASOURCE_PASSWORD="$db_password" \
FORGESYS_SECURITY_PASSWORD_PEPPER="$pepper" \
SPRING_DATA_REDIS_PORT="$REDIS_PORT" \
FORGESYS_BOOTSTRAP_PLATFORM_ADMIN_ENABLED=false \
SPRING_MAIL_PASSWORD= \
LOGGING_FILE_NAME=infra/logs/live.log \
    java "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:$DEBUG_PORT" -jar "$JAR"
