#!/bin/sh
# K-62 gateway preflight: checks the Cloudflare token BEFORE Traefik asks Let's Encrypt for the
# wildcard certificate. A bad token otherwise shows up only as silently retried ACME errors in
# the gateway log while browsers get a self-signed certificate.
# Needs (lego DNS-01): Zone -> Zone -> Read  +  Zone -> DNS -> Edit on the BASE_DOMAIN zone.
set -eu

case "$BASE_DOMAIN" in
    localhost|*.localhost)
        echo "preflight: BASE_DOMAIN=$BASE_DOMAIN is local — skipping the Cloudflare check (self-signed fallback)"
        exit 0 ;;
esac

[ -n "${CF_DNS_API_TOKEN:-}" ] || {
    echo "preflight: CLOUDFLARE_DNS_API_TOKEN is empty — set it in .env, or drop the gateway profile and use your own Traefik (README)"; exit 1; }

API=https://api.cloudflare.com/client/v4
AUTH="Authorization: Bearer ${CF_DNS_API_TOKEN}"

verify=$(curl -sS -H "$AUTH" "$API/user/tokens/verify") || {
    echo "preflight: cannot reach api.cloudflare.com (outbound HTTPS blocked?)"; exit 1; }
if ! echo "$verify" | grep -q '"status":"active"'; then
    echo "preflight: Cloudflare rejected CLOUDFLARE_DNS_API_TOKEN (invalid, revoked or expired)"; exit 1
fi

# The zone may be a parent of BASE_DOMAIN (app.example.com lives in example.com): walk up.
domain="$BASE_DOMAIN"
while :; do
    if curl -sS -H "$AUTH" "$API/zones?name=$domain" | grep -q '"id":"'; then
        echo "preflight: token active, zone $domain visible — Traefik can complete DNS-01"
        exit 0
    fi
    case "$domain" in
        *.*.*) domain=${domain#*.} ;;
        *) break ;;
    esac
done
echo "preflight: no Cloudflare zone for $BASE_DOMAIN is visible to this token — grant Zone:Read + DNS:Edit on it"
exit 1
