#!/bin/sh
# Renders alertmanager.yml from the stack's .env values (Alertmanager has no env expansion) and
# starts it. Alerts are e-mailed with the app's SMTP settings to ALERT_EMAIL; without ALERT_EMAIL
# they stay visible in the Prometheus/Alertmanager UIs only. `check` = render + validate, no start.
set -eu
CONFIG=/tmp/alertmanager.yml

if [ -n "${ALERT_EMAIL:-}" ]; then
    auth=""
    if [ "${MAIL_SMTP_AUTH:-true}" = "true" ] && [ -n "${MAIL_USERNAME:-}" ]; then
        # Password via file: never inlined into YAML (quotes/specials can't break the config).
        printf '%s' "${MAIL_PASSWORD:-}" > /tmp/smtp_password
        auth="  smtp_auth_username: '${MAIL_USERNAME}'
  smtp_auth_password_file: /tmp/smtp_password"
    fi
    cat > "$CONFIG" <<EOF
global:
  smtp_smarthost: '${MAIL_HOST}:${MAIL_PORT:-587}'
  smtp_from: '${MAIL_FROM}'
  smtp_require_tls: ${MAIL_SMTP_STARTTLS:-true}
${auth}
route:
  receiver: email
  group_by: [alertname, step]
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
receivers:
  - name: email
    email_configs:
      - to: '${ALERT_EMAIL}'
        send_resolved: true
EOF
else
    cat > "$CONFIG" <<EOF
route:
  receiver: ui-only
receivers:
  - name: ui-only
EOF
    echo "alertmanager: ALERT_EMAIL not set — alerts are visible in the Prometheus/Alertmanager UIs only"
fi

if [ "${1:-}" = "check" ]; then
    exec amtool check-config "$CONFIG"
fi
exec /bin/alertmanager --config.file="$CONFIG" --storage.path=/alertmanager
