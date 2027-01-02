#!/usr/bin/env bash
# Starts every part of FamTree in order and stops them together. If any part
# dies the container exits, so that Docker's restart policy can act on it.
set -euo pipefail

say() { echo "[famtree] $*"; }

# Passwords are made on the first start and kept with the data
umask 077
mkdir -p /data/{mongo,neo4j/data,neo4j/logs,mail,secrets}
secret() {
  local file="/data/secrets/$1"
  [[ -s "$file" ]] || head -c 36 /dev/urandom | base64 | tr '+/' '-_' >"$file"
  cat "$file"
}
export NEO4J_USERNAME=neo4j
NEO4J_PASSWORD="$(secret neo4j)"
JWT_SECRET="${JWT_SECRET:-$(secret jwt)}"
export NEO4J_PASSWORD JWT_SECRET

declare -A pids
start() {
  local name="$1"
  shift
  "$@" &
  pids[$name]=$!
}
stop() {
  trap - TERM INT
  say "stopping"
  # The databases go last, so nothing is writing to them while they close
  for name in web api mail neo4j mongo; do
    [[ -n "${pids[$name]:-}" ]] || continue
    kill -TERM "${pids[$name]}" 2>/dev/null || true
    wait "${pids[$name]}" 2>/dev/null || true
  done
}
trap 'stop; exit 0' TERM INT

wait_for() {
  local name="$1" seconds="$2"
  shift 2
  for ((i = 0; i < seconds; i++)); do
    if "$@" >/dev/null 2>&1; then
      say "$name is ready"
      return
    fi
    kill -0 "${pids[$name]}" 2>/dev/null || break
    sleep 1
  done
  say "ERROR: $name did not start"
  stop
  exit 1
}

start mongo mongod --dbpath /data/mongo --bind_ip 127.0.0.1 --wiredTigerCacheSizeGB 0.25 --quiet --logpath /data/mongo/mongod.log --logappend
start mail mailpit --database /data/mail/mail.db --smtp 127.0.0.1:1025 --listen 0.0.0.0:8025 --smtp-auth-accept-any --smtp-auth-allow-insecure --quiet

if [[ ! -f /data/neo4j/.password-set ]]; then
  neo4j-admin dbms set-initial-password "$NEO4J_PASSWORD" >/dev/null
  touch /data/neo4j/.password-set
fi
start neo4j neo4j console

wait_for mongo 60 mongosh --quiet --eval 'db.adminCommand({ping: 1}).ok'
wait_for neo4j 120 cypher-shell -u neo4j -p "$NEO4J_PASSWORD" 'RETURN 1'
NEO4J_ADDRESS=bolt://127.0.0.1:7687 SEED_FILE=/app/Countries bash /app/seed.sh

export SERVER_PORT=8081 SERVER_ADDRESS=127.0.0.1
export MONGO_URI=mongodb://127.0.0.1:27017/famt NEO4J_URI=bolt://127.0.0.1:7687
# shellcheck disable=SC2086
start api java ${JAVA_OPTS:--Xmx384m} -jar /app/api.jar
wait_for api 120 curl -fsS http://127.0.0.1:8081/actuator/health
start web caddy run --config /app/Caddyfile --adapter caddyfile
wait_for web 15 curl -fsS http://127.0.0.1:8080/

say "open http://localhost:8080 - invitation PINs and codes arrive at http://localhost:8025"

wait -n "${pids[@]}" || true
for name in "${!pids[@]}"; do
  kill -0 "${pids[$name]}" 2>/dev/null || say "ERROR: $name stopped unexpectedly"
done
stop
exit 1
