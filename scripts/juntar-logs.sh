#!/usr/bin/env bash
# Junta los logs "reales" de una corrida (Minecraft, LLM, decisiones, estado de la PC) en un .tar.gz
# sin secretos, para revisarlos despues.
# Uso: ./scripts/juntar-logs.sh [--lineas N]
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
INSTANCE_DIR="${INSTANCE_DIR:-/mnt/datos-1tb/local-ai-mc/clanky-prism/instances/ClankyBot/.minecraft}"
LLAMA_LOG="${LLAMA_LOG:-/tmp/llama-server.log}"
LLM_URL="${LLM_URL:-http://127.0.0.1:8081}"
AUTH_FILE="$PROJECT_DIR/.clanky_auth"
LINEAS=20000

while [[ $# -gt 0 ]]; do
    case "$1" in
        --lineas) LINEAS="$2"; shift 2 ;;
        -h|--help)
            cat <<HELP
Uso: $(basename "$0") [--lineas N]

Arma /tmp/clanky-logs-FECHA.tar.gz con:
  - minecraft-latest.log y el log anterior (logs del juego con todo lo del mod: [Clanky] ...)
  - el ultimo crash report, si hay
  - las ultimas N lineas (default $LINEAS) de clanky_decisions.log y del log de llama-server
  - config, estado (y memoria/RL/tumbas de la v1, si quedan); version del jar instalado y commit actual
  - estado de la PC: RAM, swap, VRAM y modelo cargado en llama-server
La contrasena de .clanky_auth y los argumentos de /login y /register se tapan con ***.
Variables opcionales: INSTANCE_DIR, LLAMA_LOG, LLM_URL.
HELP
            exit 0 ;;
        *) echo "Opcion desconocida: $1 (ver --help)" >&2; exit 2 ;;
    esac
done

STAMP="$(date +%Y%m%d-%H%M%S)"
OUT_DIR="$(mktemp -d "/tmp/clanky-logs-$STAMP.XXXX")"
trap 'rm -rf "$OUT_DIR"' EXIT

copiar_cola() {  # copiar_cola <origen> <destino>: ultimas $LINEAS lineas
    if [[ -f "$1" ]]; then
        tail -n "$LINEAS" "$1" > "$OUT_DIR/$2"
        echo "  + $2"
    else
        echo "  - (no existe) $1"
    fi
}

echo "Juntando logs en $OUT_DIR"
copiar_cola "$INSTANCE_DIR/logs/latest.log" "minecraft-latest.log"
ANTERIOR="$(ls -t "$INSTANCE_DIR"/logs/*.log.gz 2>/dev/null | head -n 1 || true)"
if [[ -n "$ANTERIOR" ]]; then
    gzip -dc "$ANTERIOR" | tail -n "$LINEAS" > "$OUT_DIR/minecraft-anterior.log"
    echo "  + minecraft-anterior.log ($(basename "$ANTERIOR"))"
fi
CRASH="$(ls -t "$INSTANCE_DIR"/crash-reports/*.txt 2>/dev/null | head -n 1 || true)"
if [[ -n "$CRASH" ]]; then
    cp "$CRASH" "$OUT_DIR/crash-report.txt"
    echo "  + crash-report.txt ($(basename "$CRASH"))"
fi
copiar_cola "$PROJECT_DIR/clanky_decisions.log" "clanky_decisions.log"
copiar_cola "$LLAMA_LOG" "llama-server.log"
for f in clanky_ai_config.json clanky_state.json clanky_story.json clanky_memory.json clanky_rl.json clanky_graves.json; do
    [[ -f "$PROJECT_DIR/$f" ]] && cp "$PROJECT_DIR/$f" "$OUT_DIR/" && echo "  + $f"
done

{
    echo "fecha: $(date -Is)"
    echo "commit: $(git -C "$PROJECT_DIR" rev-parse --short HEAD 2>/dev/null || echo '?') ($(git -C "$PROJECT_DIR" branch --show-current 2>/dev/null || echo '?'))"
    echo "jar instalado: $(ls "$INSTANCE_DIR"/mods/baritone-ai-*.jar 2>/dev/null | xargs -r -n1 basename | tr '\n' ' ')"
    echo "modelo en llama-server: $(curl -fsS --max-time 3 "$LLM_URL/v1/models" 2>/dev/null || echo 'no responde')"
    echo; echo "== RAM / swap"; free -h 2>/dev/null || true
    zramctl 2>/dev/null || true
    echo; echo "== VRAM"; rocm-smi --showmeminfo vram 2>/dev/null || echo "(rocm-smi no disponible)"
    echo; echo "== procesos"; ps -eo pid,rss,etime,comm 2>/dev/null | grep -E 'java|llama' || true
} > "$OUT_DIR/estado-pc.txt"
echo "  + estado-pc.txt"

# Tapar secretos en todo lo juntado
SECRET=""
[[ -f "$AUTH_FILE" ]] && SECRET="$(tr -d '\r\n' < "$AUTH_FILE")"
for f in "$OUT_DIR"/*; do
    [[ -f "$f" ]] || continue
    if [[ -n "$SECRET" ]]; then
        CLANKY_SECRET="$SECRET" perl -pi -e 's/\Q$ENV{CLANKY_SECRET}\E/***/g' "$f"
    fi
    perl -pi -e 's{(/?\b(?:login|register)\s+)\S+(\s+\S+)?}{$1***}gi' "$f"
done
if [[ -n "$SECRET" ]] && grep -rqF -- "$SECRET" "$OUT_DIR"; then
    echo "Error: la contrasena sigue apareciendo en los logs; no se genera el archivo." >&2
    exit 1
fi

ARCHIVO="/tmp/clanky-logs-$STAMP.tar.gz"
tar -czf "$ARCHIVO" -C "$OUT_DIR" .
echo
echo "Listo: $ARCHIVO ($(du -h "$ARCHIVO" | cut -f1))"
echo "Ojo: incluye chat del server, nombres de jugadores y coordenadas. Compartirlo en privado, no en el repo publico."
