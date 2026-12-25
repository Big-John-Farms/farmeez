#!/usr/bin/env bash
# Farmeez installer: checks Docker, writes .env with fresh secrets (only if missing), starts the bundle.
# Usage:  ./install.sh            (run from the farmeez folder; asks for sudo only to install Docker)
set -euo pipefail
cd "$(dirname "$0")"

say() { printf '\033[1;32m==>\033[0m %s\n' "$*"; }
die() { printf '\033[1;31mError:\033[0m %s\n' "$*" >&2; exit 1; }

# 1. Docker + Compose plugin
if ! command -v docker >/dev/null 2>&1 || ! docker compose version >/dev/null 2>&1; then
  if command -v apt-get >/dev/null 2>&1; then
    say "Installing Docker from your distribution's packages (needs sudo)"
    sudo apt-get update
    if apt-cache show docker-compose-v2 >/dev/null 2>&1; then
      sudo apt-get install -y docker.io docker-compose-v2
    elif apt-cache show docker-compose-plugin >/dev/null 2>&1; then
      sudo apt-get install -y docker.io docker-compose-plugin
    else
      die "No Docker Compose v2 package found. Install Docker Engine from https://docs.docker.com/engine/install/ and run this again."
    fi
    sudo systemctl enable --now docker
  else
    die "Docker is not installed. Install Docker Engine + Compose plugin (https://docs.docker.com/engine/install/) and run this again."
  fi
fi

DOCKER="docker"
if ! docker info >/dev/null 2>&1; then
  DOCKER="sudo docker"
  say "Using sudo for docker (add yourself to the docker group to avoid this: sudo usermod -aG docker \$USER, then log out/in)"
fi

# 2. .env (never overwritten)
if [ -f .env ]; then
  say ".env already exists; keeping it"
else
  rnd() { head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n'; }
  # hostname -I does not exist everywhere (macOS, some busybox); never let it stop the install.
  ip="$(hostname -I 2>/dev/null | awk '{print $1}' || true)"
  hosts="localhost"; sni="localhost"
  [ -n "$ip" ] && hosts="${ip}, $(hostname).local, localhost" && sni="$ip"
  devpw="$(rnd | cut -c1-20)"
  sed -e "s|^FARMEEZ_HOSTS=.*|FARMEEZ_HOSTS=${hosts}|" \
      -e "s|^FARMEEZ_SNI=.*|FARMEEZ_SNI=${sni}|" \
      -e "s|^SECRET_KEY=.*|SECRET_KEY=$(rnd)|" \
      -e "s|^DB_PASSWORD=.*|DB_PASSWORD=$(rnd | cut -c1-32)|" \
      -e "s|^MQTT_API_PASSWORD=.*|MQTT_API_PASSWORD=$(rnd | cut -c1-32)|" \
      -e "s|^MQTT_DEVICE_PASSWORD=.*|MQTT_DEVICE_PASSWORD=${devpw}|" \
      -e "s|^INGEST_KEY=.*|INGEST_KEY=$(rnd | cut -c1-32)|" \
      .env.example > .env
  chmod 600 .env
  say "Wrote .env (secrets are in that file; keep a copy somewhere safe)"
fi
mkdir -p backups

# 3. Start
say "Building and starting Farmeez (first run takes a few minutes)"
$DOCKER compose up -d --build

host="$(grep '^FARMEEZ_HOSTS=' .env | cut -d= -f2 | cut -d, -f1 | tr -d ' ')"
for _ in $(seq 1 60); do
  if curl -fsk --noproxy '*' "https://${host}/api/health" >/dev/null 2>&1; then break; fi
  sleep 2
done
curl -fsk --noproxy '*' "https://${host}/api/health" >/dev/null 2>&1 || die "Farmeez did not answer yet. Check: $DOCKER compose logs api"

cat <<MSG

Farmeez is running.

  1. Create the owner account: open   https://${host}   (first time only).
  2. Phones: install the Farmeez Go app and pair it from Settings > People (see README).
     A phone that only uses the browser needs the certificate first:   http://${host}/ca.crt
  3. Sensors/controllers: MQTT ${host}:1883, user "$(grep '^MQTT_DEVICE_USER=' .env | cut -d= -f2)", password in .env (MQTT_DEVICE_PASSWORD).

MSG
