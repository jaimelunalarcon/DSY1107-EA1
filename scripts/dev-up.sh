#!/usr/bin/env bash
# =============================================================================
# Levanta el stack LOCAL para demos EP2/EP5 (Docker + microservicios Spring).
#
#   ./scripts/dev-up.sh              # Kafka + Rabbit + fx + kafka-admin + notif + rabbit-admin + backend
#   ./scripts/dev-up.sh --kafka      # solo Kafka + fx-ms + kafka-admin-ms
#   ./scripts/dev-up.sh --no-backend # sin backend (útil si solo miras Kafka UI)
#
# Logs:   .dev/logs/<servicio>.log
# PIDs:   .dev/pids/<servicio>.pid
# Parar:  ./scripts/dev-down.sh
# =============================================================================

set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEV="$RAIZ/.dev"
LOGS="$DEV/logs"
PIDS="$DEV/pids"

SOLO_KAFKA=0
CON_BACKEND=1

for arg in "$@"; do
  case "$arg" in
    --kafka) SOLO_KAFKA=1 ;;
    --no-backend) CON_BACKEND=0 ;;
    -h|--help)
      sed -n '2,14p' "$0"
      exit 0
      ;;
    *)
      echo "Opción desconocida: $arg (usa --help)" >&2
      exit 1
      ;;
  esac
done

mkdir -p "$LOGS" "$PIDS"

# --- Java ---
if [[ -z "${JAVA_HOME:-}" ]]; then
  if [[ -d /Library/Java/JavaVirtualMachines/jdk-22.jdk/Contents/Home ]]; then
    export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-22.jdk/Contents/Home
  elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home 2>/dev/null || true)"
  fi
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi
command -v java >/dev/null 2>&1 || { echo "No hay Java en PATH. Exporta JAVA_HOME." >&2; exit 1; }
command -v docker >/dev/null 2>&1 || { echo "Falta docker." >&2; exit 1; }

ya_corre() {
  local nombre="$1" puerto="$2"
  if [[ -f "$PIDS/$nombre.pid" ]] && kill -0 "$(cat "$PIDS/$nombre.pid")" 2>/dev/null; then
    echo "  · $nombre ya corre (pid $(cat "$PIDS/$nombre.pid"))"
    return 0
  fi
  if lsof -nP -iTCP:"$puerto" -sTCP:LISTEN >/dev/null 2>&1; then
    echo "  · $nombre: puerto $puerto ocupado (otro proceso). No lo relanzo."
    return 0
  fi
  return 1
}

arrancar_ms() {
  local nombre="$1" dir="$2" puerto="$3"
  if ya_corre "$nombre" "$puerto"; then
    return 0
  fi
  echo "  → $nombre (:$puerto) — empaquetando jar…"
  (
    cd "$RAIZ/$dir"
    ./mvnw -q -DskipTests package
    # Preferir jar: spring-boot:run muere fácil si cierra la terminal/agente
    local jar
    jar="$(ls -1 target/*.jar 2>/dev/null | grep -v '\.original$' | grep -v 'sources' | head -1)"
    if [[ -z "$jar" ]]; then
      echo "No hay jar en $dir/target" >&2
      exit 1
    fi
    nohup java -jar "$jar" >"$LOGS/$nombre.log" 2>&1 &
    echo $! >"$PIDS/$nombre.pid"
  )
}

esperar_http() {
  local url="$1" etiqueta="$2" intentos="${3:-40}"
  local i=1
  while (( i <= intentos )); do
    if curl -sf --connect-timeout 1 "$url" >/dev/null 2>&1; then
      echo "  ✓ $etiqueta"
      return 0
    fi
    sleep 1
    ((i++)) || true
  done
  echo "  ✗ $etiqueta no respondió a tiempo → $LOGS (revisa el .log)" >&2
  return 1
}

echo "== Docker =="
echo "  → Kafka + ZK + UI"
docker compose -f "$RAIZ/docker/kafka/docker-compose.yml" up -d

if [[ "$SOLO_KAFKA" -eq 0 ]]; then
  echo "  → RabbitMQ (3 nodos)"
  docker compose -f "$RAIZ/docker/rabbitmq/docker-compose.yml" up -d
fi

echo
echo "== Microservicios =="
arrancar_ms fx-ms fx-ms 8083
arrancar_ms kafka-admin-ms kafka-admin-ms 8084

if [[ "$SOLO_KAFKA" -eq 0 ]]; then
  arrancar_ms notificaciones-ms notificaciones-ms 8081
  arrancar_ms rabbit-admin-ms rabbit-admin-ms 8082
  if [[ "$CON_BACKEND" -eq 1 ]]; then
    arrancar_ms backend backend 8080
  fi
fi

echo
echo "== Esperando health =="
esperar_http "http://localhost:8083/actuator/health" "fx-ms :8083" || true
esperar_http "http://localhost:8084/actuator/health" "kafka-admin-ms :8084" || true
if [[ "$SOLO_KAFKA" -eq 0 ]]; then
  esperar_http "http://localhost:8081/actuator/health" "notificaciones-ms :8081" || true
  esperar_http "http://localhost:8082/actuator/health" "rabbit-admin-ms :8082" || true
  if [[ "$CON_BACKEND" -eq 1 ]]; then
    esperar_http "http://localhost:8080/actuator/health" "backend :8080" || true
  fi
fi

echo
echo "== Listo =="
echo "  Kafka UI:     http://localhost:8090"
echo "  fx-ms:        http://localhost:8083/api/cotizaciones/USD"
echo "  kafka-admin:  http://localhost:8084/api/topicos"
if [[ "$SOLO_KAFKA" -eq 0 ]]; then
  echo "  Rabbit UI:    http://localhost:15672  (admin / admin123)"
  echo "  backend:      http://localhost:8080/actuator/health"
fi
echo
echo "  Logs:  tail -f .dev/logs/fx-ms.log"
echo "  Parar: ./scripts/dev-down.sh"
echo
echo "  Front (aparte, con Cognito en AWS):"
echo "    ./deploy.sh --config-local --api-local && cd frontend && npm run dev"
