#!/bin/sh
# K-62 prod secrets: generated ONCE into infra/secrets (bind mount), never overwritten, never
# logged. Layout = Spring configtree (directory path = property name); the app reads it at
# /run/secrets/forgesys, Postgres reads the DB password via POSTGRES_PASSWORD_FILE.
#
# Migrating an install that already has data: set POSTGRES_PASSWORD / PASSWORD_PEPPER in .env
# BEFORE the first run of this script — a new pepper invalidates every stored password hash.
set -eu
umask 077

APP_UID=10001          # Dockerfile `systemuser`
SECRETS=/secrets

random_secret() {
    head -c 64 /dev/urandom | base64 | tr -d '\n/+=' | cut -c1-"${1:-48}"
}

# write_once <configtree path> <value>
write_once() {
    target="$SECRETS/$1"
    [ -s "$target" ] && return 0
    mkdir -p "$(dirname "$target")"
    printf '%s' "$2" > "$target"
    echo "init-secrets: created $1"
}

write_once spring/datasource/password "${POSTGRES_PASSWORD:-$(random_secret)}"
write_once forgesys/security/password-pepper "${PASSWORD_PEPPER:-$(random_secret)}"
write_once forgesys/bootstrap/platform-admin/password "${PLATFORM_ADMIN_INITIAL_PASSWORD:-$(random_secret 24)}"

if [ ! -s "$SECRETS/jwt/rsa/private-key-pem" ]; then
    apk add --no-cache openssl >/dev/null
    mkdir -p "$SECRETS/jwt/rsa"
    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$SECRETS/jwt/rsa/private-key-pem" 2>/dev/null
    openssl pkey -in "$SECRETS/jwt/rsa/private-key-pem" -pubout -out "$SECRETS/jwt/rsa/public-key-pem"
    echo "init-secrets: created jwt/rsa key pair"
fi

# The app runs as APP_UID (read-only); Postgres reads its file as root during init.
chown -R "$APP_UID:$APP_UID" "$SECRETS"
find "$SECRETS" -type d -exec chmod 500 {} +
find "$SECRETS" -type f -exec chmod 400 {} +
echo "init-secrets: ready"
