#!/bin/sh
# Build the password and ACL files from environment variables plus per-sensor
# fragments written by the Hub on the shared mqtt-auth volume. Anonymous access
# is off. This rebuilds passwd/acl from scratch on each load/reload: hand-added
# lines in those files are NOT preserved. Put extra broker users in $AUTH_DIR as
# *.passwd / *.acl fragment files instead.
# A small loop in this same process reloads Mosquitto (SIGHUP) when the
# fragments change, so no extra service is needed.
set -eu
: "${MQTT_API_PASSWORD:?set MQTT_API_PASSWORD in .env}"
: "${MQTT_DEVICE_PASSWORD:?set MQTT_DEVICE_PASSWORD in .env}"
CONF_DIR="${MQTT_CONF_DIR:-/mosquitto/config}"
AUTH_DIR="${MQTT_AUTH_DIR:-/mosquitto/auth}"
CONF="${MQTT_CONF:-$CONF_DIR/mosquitto.conf}"
PW="$CONF_DIR/passwd"
ACL="$CONF_DIR/acl"
API_USER="${MQTT_API_USER:-farmeez-api}"
DEVICE_USER="${MQTT_DEVICE_USER:-devices}"
RELOAD_SECONDS="${MQTT_RELOAD_SECONDS:-2}"

rebuild() {
  umask 077
  : > "$PW"
  : > "$ACL"
  chmod 600 "$PW" "$ACL" 2>/dev/null || true
  mosquitto_passwd -b "$PW" "$API_USER" "$MQTT_API_PASSWORD"
  mosquitto_passwd -b "$PW" "$DEVICE_USER" "$MQTT_DEVICE_PASSWORD"
  # Shared logins keep full access (as before) until each sensor is moved.
  {
    printf 'user %s\ntopic readwrite #\n' "$API_USER"
    printf 'user %s\ntopic readwrite #\n' "$DEVICE_USER"
  } > "$ACL"
  for f in "$AUTH_DIR"/*.passwd; do
    [ -f "$f" ] || continue
    cat "$f" >> "$PW"
  done
  for f in "$AUTH_DIR"/*.acl; do
    [ -f "$f" ] || continue
    printf '\n' >> "$ACL"
    cat "$f" >> "$ACL"
  done
  chmod 600 "$PW" "$ACL" 2>/dev/null || true
  chown mosquitto:mosquitto "$PW" "$ACL" 2>/dev/null || true
}

fragment_stamp() {
  {
    cat "$AUTH_DIR"/*.passwd "$AUTH_DIR"/*.acl 2>/dev/null || true
  } | md5sum | cut -d' ' -f1
}

rebuild
mosquitto -c "$CONF" &
MOSQ_PID=$!
STOPPING=0
trap 'STOPPING=1; kill -TERM "$MOSQ_PID" 2>/dev/null || true' TERM INT
LAST="$(fragment_stamp)"
while kill -0 "$MOSQ_PID" 2>/dev/null; do
  sleep "$RELOAD_SECONDS" &
  wait $! 2>/dev/null || true
  [ "$STOPPING" = "1" ] && break
  NOW="$(fragment_stamp)"
  if [ "$NOW" != "$LAST" ]; then
    rebuild
    kill -HUP "$MOSQ_PID" 2>/dev/null || true
    LAST="$NOW"
  fi
done
STATUS=0
wait "$MOSQ_PID" || STATUS=$?
if [ "$STOPPING" = "1" ]; then
  exit 0
fi
exit "$STATUS"
