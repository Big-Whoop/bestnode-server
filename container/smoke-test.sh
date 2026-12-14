#!/usr/bin/env bash
# Smoke test of the server's image and Compose file (F31 §8): builds the image from the jars in server/build/libs,
# starts server and database with Docker or with rootless Podman, and checks that the site answers, that the
# initial admin can sign in, and that the containers run as the spec says.
#
#   ./gradlew :bestnode-server:bootJar :bestnode-server:launcherJar
#   container/smoke-test.sh docker      # or: podman
#
# BESTNODE_LIBS names another folder with the two jars, BESTNODE_PORT another port than 18080.
set -euo pipefail

engine="${1:?docker or podman}"
root="$(cd "$(dirname "$0")/.." && pwd)"
libs="${BESTNODE_LIBS:-$root/server/build/libs}"
jar="$(ls "$libs"/bestnode-server-[0-9]*.jar | grep -v -- '-plain' | head -n 1)"
version="$(basename "$jar" .jar)"; version="${version#bestnode-server-}"
port="${BESTNODE_PORT:-18080}"

case "$engine" in
  docker) compose=(docker compose) ;;
  # podman-compose where it is installed; else Podman's own `compose`, which runs docker-compose against the
  # Podman socket (`systemctl --user start podman.socket`). BESTNODE_COMPOSE names another one.
  podman) if command -v podman-compose > /dev/null; then compose=(podman-compose); else compose=(podman compose); fi ;;
  *) echo "docker or podman, not $engine"; exit 2 ;;
esac
if [ -n "${BESTNODE_COMPOSE:-}" ]; then read -r -a compose <<< "$BESTNODE_COMPOSE"; fi

work="$(mktemp -d)"
cleanup() {
  status=$?
  if [ "$status" -ne 0 ]; then
    (cd "$work" && "${compose[@]}" logs 2>&1 | tail -n 200) || true
  fi
  (cd "$work" && "${compose[@]}" down -v > /dev/null 2>&1) || true
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT

echo "== image $version with $engine"
"$engine" build -q -f "$root/container/Containerfile" --build-arg "VERSION=$version" \
  -t ghcr.io/big-whoop/bestnode-server:smoke "$libs"

cp "$root/container/compose.yaml" "$root/container/.env.example" "$work/"
cd "$work"
sed -e 's/^BESTNODE_VERSION=.*/BESTNODE_VERSION=smoke/' .env.example > .env
{
  echo "BESTNODE_PORT=$port"
  echo "BESTNODE_SITE_URL=http://localhost:$port"
} >> .env
mkdir -m 700 secrets
openssl rand -hex 32 > secrets/database-password

echo "== compose up"
"${compose[@]}" up -d

echo "== the site answers"
for attempt in $(seq 1 90); do
  if curl -fsS --noproxy '*' "http://127.0.0.1:$port/actuator/health/liveness" 2> /dev/null | grep -q '"UP"'; then
    break
  fi
  [ "$attempt" -lt 90 ] || { echo "the server did not come up"; exit 1; }
  sleep 2
done
curl -fsS --noproxy '*' "http://127.0.0.1:$port/api/site" > /dev/null

server="$("$engine" ps --format '{{.Names}}' | grep -E 'bestnode[-_]server' | head -n 1)"
database="$("$engine" ps --format '{{.Names}}' | grep -E 'bestnode[-_]db' | head -n 1)"

echo "== the initial admin signs in (F13)"
# the server logs it once the database is migrated, which may be after liveness answers
for attempt in $(seq 1 60); do
  password="$("$engine" logs "$server" 2>&1 | sed -n 's/^ *password: *//p' | tail -n 1)"
  [ -z "$password" ] || break
  [ "$attempt" -lt 60 ] || { echo "no initial password in the log"; exit 1; }
  sleep 2
done
jar_file="$work/cookies"
curl -fsS --noproxy '*' -c "$jar_file" "http://127.0.0.1:$port/api/site" > /dev/null
token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar_file")"
code="$(curl -sS --noproxy '*' -o "$work/sign-in" -w '%{http_code}' -b "$jar_file" -c "$jar_file" \
  -H "X-XSRF-TOKEN: $token" -H 'Content-Type: application/json' \
  -d "{\"login\":\"admin\",\"password\":\"$password\"}" "http://127.0.0.1:$port/api/session")"
[ "$code" = 200 ] || [ "$code" = 204 ] || { echo "sign-in answered $code: $(cat "$work/sign-in")"; exit 1; }

echo "== the containers: user 10001, read-only root, no capabilities, the password only as a file"
[ "$("$engine" exec "$server" id -u)" = 10001 ] || { echo "the server does not run as 10001"; exit 1; }
[ "$("$engine" inspect "$server" --format '{{.HostConfig.ReadonlyRootfs}}')" = true ] || { echo "root is writable"; exit 1; }
"$engine" exec "$server" grep -q '^CapEff:[[:space:]]*0000000000000000$' /proc/1/status || { echo "the server has capabilities"; exit 1; }
if "$engine" exec "$server" touch /opt/bestnode/x 2> /dev/null; then echo "the image's folder is writable"; exit 1; fi
secret="$(cat secrets/database-password)"
configuration="$("$engine" inspect "$server" "$database")"
if grep -qF "$secret" <<< "$configuration"; then echo "the password is in a container's configuration"; exit 1; fi
"$engine" exec "$server" test -r /run/secrets/BESTNODE_DATABASE_PASSWORD
"$engine" exec "$server" test -w /var/lib/bestnode/syzygy || { echo "the tablebase download folder is not writable"; exit 1; }

echo "== the data survives down and up"
first_logs="$("$engine" logs "$server" 2>&1)"
grep -q "Migrating schema" <<< "$first_logs" || { echo "the first start created no schema (or Flyway logs otherwise)"; exit 1; }
"${compose[@]}" down > /dev/null 2>&1
"${compose[@]}" up -d > /dev/null 2>&1
for attempt in $(seq 1 90); do
  if curl -fsS --noproxy '*' "http://127.0.0.1:$port/actuator/health/liveness" 2> /dev/null | grep -q '"UP"'; then
    break
  fi
  [ "$attempt" -lt 90 ] || { echo "the server did not come back"; exit 1; }
  sleep 2
done
server="$("$engine" ps --format '{{.Names}}' | grep -E 'bestnode[-_]server' | head -n 1)"
logs="$("$engine" logs "$server" 2>&1)"
if grep -q "Migrating schema" <<< "$logs"; then echo "the database was empty again"; exit 1; fi

echo "== ok: $engine"
