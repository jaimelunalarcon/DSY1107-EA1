#!/usr/bin/env bash
# Para microservicios arrancados con ./scripts/dev-up.sh
#   ./scripts/dev-down.sh           # solo Java (MS)
#   ./scripts/dev-down.sh --docker  # también baja Kafka y Rabbit

set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PIDS="$RAIZ/.dev/pids"
BAJAR_DOCKER=0

for arg in "$@"; do
  case "$arg" in
    --docker) BAJAR_DOCKER=1 ;;
    -h|--help)
      sed -n '2,5p' "$0"
      exit 0
      ;;
  esac
done

echo "== Parando microservicios =="
if [[ -d "$PIDS" ]]; then
  for f in "$PIDS"/*.pid; do
    [[ -f "$f" ]] || continue
    nombre="$(basename "$f" .pid)"
    pid="$(cat "$f" 2>/dev/null || true)"
    if [[ -n "${pid:-}" ]] && kill -0 "$pid" 2>/dev/null; then
      # mvnw + java hijo: matar el grupo de proceso
      kill "$pid" 2>/dev/null || true
      # hijos spring-boot a veces quedan
      pkill -P "$pid" 2>/dev/null || true
      echo "  · $nombre (pid $pid)"
    fi
    rm -f "$f"
  done
fi

# Puertos típicos por si quedó un java huérfano
for puerto in 8080 8081 8082 8083 8084; do
  pids="$(lsof -nP -iTCP:"$puerto" -sTCP:LISTEN -t 2>/dev/null || true)"
  if [[ -n "$pids" ]]; then
    echo "  · liberando :$puerto ($pids)"
    # shellcheck disable=SC2086
    kill $pids 2>/dev/null || true
  fi
done

if [[ "$BAJAR_DOCKER" -eq 1 ]]; then
  echo "== Docker =="
  docker compose -f "$RAIZ/docker/kafka/docker-compose.yml" down || true
  docker compose -f "$RAIZ/docker/rabbitmq/docker-compose.yml" down || true
fi

echo "Listo."
