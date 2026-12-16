#!/bin/sh
# Build the password file from environment variables on every start; anonymous access is off.
set -eu
: "${MQTT_API_PASSWORD:?set MQTT_API_PASSWORD in .env}"
: "${MQTT_DEVICE_PASSWORD:?set MQTT_DEVICE_PASSWORD in .env}"
PW=/mosquitto/config/passwd
umask 077
: > "$PW"
mosquitto_passwd -b "$PW" farmeez-api "$MQTT_API_PASSWORD"
mosquitto_passwd -b "$PW" "${MQTT_DEVICE_USER:-devices}" "$MQTT_DEVICE_PASSWORD"
chown mosquitto:mosquitto "$PW" 2>/dev/null || true
exec mosquitto -c /mosquitto/config/mosquitto.conf
