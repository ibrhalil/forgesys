#!/usr/bin/env bash
# K-62 amend 5: set a new platform console (super admin) password — forgotten, stale or locked
# out; platform accounts have no in-app password change yet.
#
#   infra/tools/reset-platform-admin.sh              # asks for the new password (min 12 characters)
#   infra/tools/reset-platform-admin.sh --generate   # random password, printed once on this terminal
#   printf '%s' "$PW" | infra/tools/reset-platform-admin.sh   # from stdin (never as an argument)
#
# Writes the password to infra/secrets/forgesys/bootstrap/platform-admin/password (that file stays
# the truth), then runs a throwaway app container that sets it on the admin (PLATFORM_ADMIN_EMAIL /
# SYSTEM_EMAIL from .env), unlocks + re-enables the account and ends every session, and exits. The
# running stack is not restarted. The password never goes through env vars, arguments or logs; on
# failure the old file content is restored. Needs an app image built from this version
# (`docker compose build app`; `up -d --build` does it).
set -euo pipefail
cd "$(dirname "$0")/../.."

SECRET=forgesys/bootstrap/platform-admin/password
MIN_LENGTH=12

die() { echo "reset-platform-admin: $*" >&2; exit 1; }
secrets_sh() { docker run --rm -i -v "$PWD/infra/secrets:/secrets" alpine:3.22 sh -ec "$1"; }
read_secret() { secrets_sh "cat /secrets/$SECRET 2>/dev/null || true" </dev/null; }
# chmod first: a read-only (0400) file refuses even a root container's write.
write_secret() { secrets_sh "umask 077; chmod 600 /secrets/$SECRET; cat > /secrets/$SECRET; chown 10001:10001 /secrets/$SECRET"; }

command -v docker >/dev/null || die "docker not found"

if [ "${1:-}" = "--generate" ]; then
    PASSWORD=$(head -c 64 /dev/urandom | base64 | tr -d '\n/+=' | cut -c1-24)
    GENERATED=1
elif [ -t 0 ]; then
    read -r -s -p "New platform admin password (min $MIN_LENGTH characters): " PASSWORD; echo
    read -r -s -p "Repeat: " REPEAT; echo
    [ "$PASSWORD" = "$REPEAT" ] || die "the two passwords differ"
else
    IFS= read -r PASSWORD || true
fi
[ "${#PASSWORD}" -ge "$MIN_LENGTH" ] || die "the password must be at least $MIN_LENGTH characters"

OLD=$(read_secret)
[ -n "$OLD" ] || die "no password file yet — start the stack once first (docker compose up -d --build --wait)"

WRITTEN=0
DONE=0
LOG=
restore() {
    { [ "$WRITTEN" -eq 1 ] && [ "$DONE" -eq 0 ]; } || return 0
    if printf '%s' "$OLD" | write_secret; then
        echo "reset-platform-admin: failed — old password file restored" >&2
    else
        echo "reset-platform-admin: failed AND the old password file could not be restored — check infra/secrets/$SECRET" >&2
    fi
}
trap 'restore; [ -z "$LOG" ] || rm -f "$LOG"' EXIT

printf '%s' "$PASSWORD" | write_secret || die "cannot write infra/secrets/$SECRET (permissions? ls -ln infra/secrets/$SECRET)"
WRITTEN=1

LOG=$(mktemp)
if docker compose run --rm -T -e FORGESYS_BOOTSTRAP_PLATFORM_ADMIN_RESET=true app >"$LOG" 2>&1; then
    DONE=1
    grep -o 'Platform admin password reset (email=[^)]*)' "$LOG" | head -1 || true
    echo "Done. Every platform session was ended; sign in with the new password."
    [ -z "${GENERATED:-}" ] || echo "New password (shown once; also in infra/secrets/$SECRET): $PASSWORD"
else
    echo "--- last lines of the reset container's output:" >&2
    tail -n 15 "$LOG" | cut -c1-300 >&2
    exit 1
fi
