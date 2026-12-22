#!/usr/bin/env bash
# Cambia el modelo local de Clanky sin apagar el bot. Ver --help.
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODELS_DIRS="${MODELS_DIRS:-/mnt/datos-1tb/local-ai-models:/mnt/datos-ia/local-ai/models}"
RUN_SCRIPT="${RUN_SCRIPT:-$PROJECT_DIR/scripts/run-minecraft-ai.sh}"
CONF="${MODELOS_CONF:-$PROJECT_DIR/scripts/modelos.conf}"
CONFIG_JSON="${CONFIG_JSON:-$PROJECT_DIR/clanky_ai_config.json}"
PORT="${PORT:-8081}"
ESPERA="${ESPERA:-180}"
URL="http://127.0.0.1:$PORT"

ayuda() {
    cat <<HELP
Uso:
  $(basename "$0")                 muestra los modelos y pregunta cual usar
  $(basename "$0") 2               usa el numero 2 de la lista
  $(basename "$0") qwen3-14b       usa el que tenga ese texto en el nombre
  $(basename "$0") --listar        solo muestra la lista
  $(basename "$0") --actual        dice cual esta cargado

Reinicia llama-server con el modelo elegido y actualiza "model" en clanky_ai_config.json. El bot puede seguir
prendido: mientras carga usa las reglas. Si el modelo nuevo no arranca, vuelve al anterior.
Para sumar un modelo, copiar el .gguf a una de estas carpetas: ${MODELS_DIRS//:/ , }
Contexto y flags de cada modelo: scripts/modelos.conf
HELP
}

MODELOS=()
buscar_modelos() {
    local dirs dir f
    IFS=':' read -r -a dirs <<< "$MODELS_DIRS"
    for dir in "${dirs[@]}"; do
        [[ -d "$dir" ]] || continue
        while IFS= read -r f; do
            # Sin los proyectores de vision ni las partes 2 en adelante de un modelo partido
            case "$(basename "$f")" in
                mmproj*) continue ;;
                *-of-*) [[ "$f" == *-00001-of-* ]] || continue ;;
            esac
            MODELOS+=("$f")
        done < <(find "$dir" -maxdepth 3 -type f -name '*.gguf' | sort)
    done
    if [[ ${#MODELOS[@]} -eq 0 ]]; then
        echo "Error: no hay archivos .gguf en ${MODELS_DIRS//:/ ni en }" >&2
        exit 1
    fi
}

# Ruta del modelo con el que arranco el llama-server de ahora (vacio si no hay)
modelo_actual() {
    local pid
    pid="$(pgrep -x llama-server | head -n 1 || true)"
    [[ -n "$pid" ]] || return 0
    tr '\0' '\n' < "${PROC_DIR:-/proc}/$pid/cmdline" 2>/dev/null | grep -x -A1 -e '-m' | tail -n 1 || true
}

listar() {
    local actual i marca
    actual="$(modelo_actual)"
    echo "Modelos disponibles:"
    for i in "${!MODELOS[@]}"; do
        marca=" "
        [[ "${MODELOS[$i]}" == "$actual" ]] && marca="*"
        printf ' %s %2d) %-52s %s\n' "$marca" "$((i + 1))" "$(basename "${MODELOS[$i]}")" "$(du -h "${MODELOS[$i]}" | cut -f1)"
    done
    echo "(* = cargado ahora)"
}

elegir() {  # elegir <numero o texto>: deja la ruta en ELEGIDO
    local que="$1" f nombre hallados=()
    if [[ "$que" =~ ^[0-9]+$ ]] && (( 10#$que >= 1 && 10#$que <= ${#MODELOS[@]} )); then
        ELEGIDO="${MODELOS[$((10#$que - 1))]}"
        return
    fi
    for f in "${MODELOS[@]}"; do
        nombre="$(basename "$f")"
        if [[ "${nombre,,}" == *"${que,,}"* ]]; then hallados+=("$f"); fi
    done
    if [[ ${#hallados[@]} -eq 1 ]]; then
        ELEGIDO="${hallados[0]}"
        return
    fi
    if [[ ${#hallados[@]} -eq 0 ]]; then
        echo "Error: ningun modelo coincide con '$que'. Ver $(basename "$0") --listar" >&2
    else
        echo "Error: '$que' coincide con varios:" >&2
        printf '  %s\n' "${hallados[@]##*/}" >&2
    fi
    exit 1
}

recortar() { local s="$1"; s="${s#"${s%%[![:space:]]*}"}"; printf '%s' "${s%"${s##*[![:space:]]}"}"; }

leer_ajustes() {  # leer_ajustes <ruta>: deja CTX y FLAGS
    local nombre patron ctx flags
    nombre="$(basename "$1")"
    CTX=8192
    FLAGS=()
    [[ -f "$CONF" ]] || return 0
    while IFS='|' read -r patron ctx flags || [[ -n "$patron" ]]; do
        patron="$(recortar "$patron")"
        [[ -z "$patron" || "$patron" == \#* ]] && continue
        # shellcheck disable=SC2053
        if [[ "$nombre" == $patron ]]; then
            CTX="$(recortar "$ctx")"
            read -r -a FLAGS <<< "$(recortar "${flags:-}")"
            return 0
        fi
    done < "$CONF"
}

arrancar() {  # arrancar <ruta>: 0 si quedo respondiendo
    local i lanzador
    leer_ajustes "$1"
    echo "Cargando $(basename "$1") (contexto $CTX${FLAGS[*]:+, ${FLAGS[*]}})..."
    setsid nohup "$RUN_SCRIPT" "$1" "$CTX" "$PORT" ${FLAGS[@]+"${FLAGS[@]}"} > /tmp/clanky-modelo.log 2>&1 < /dev/null &
    lanzador=$!
    for ((i = 0; i < ESPERA; i++)); do
        if curl -fsS --max-time 2 "$URL/health" > /dev/null 2>&1; then
            echo "Listo: responde en $URL (tardo ${i}s)"
            return 0
        fi
        if (( i > 3 )) && ! kill -0 "$lanzador" 2>/dev/null && [[ -z "$(pgrep -x llama-server || true)" ]]; then
            break
        fi
        sleep 1
    done
    echo "Error: $(basename "$1") no arranco. Ultimas lineas de /tmp/clanky-modelo.log:" >&2
    tail -n 8 /tmp/clanky-modelo.log >&2 || true
    return 1
}

frenar() {
    local i
    [[ -n "$(pgrep -x llama-server || true)" ]] || return 0
    echo "Frenando el modelo actual..."
    pkill -x llama-server || true
    for ((i = 0; i < 20; i++)); do
        [[ -n "$(pgrep -x llama-server || true)" ]] || return 0
        sleep 1
    done
    echo "Error: llama-server no se cerro en 20s; cerralo a mano y proba de nuevo." >&2
    exit 1
}

anotar() {  # el bot relee la config solo
    local nombre
    [[ -f "$CONFIG_JSON" ]] || return 0
    nombre="$(basename "$1" | sed 's/[&|\\"]/\\&/g')"
    sed -i "s|^\(\s*\"model\"\s*:\s*\)\"[^\"]*\"|\1\"$nombre\"|" "$CONFIG_JSON"
}

case "${1:-}" in
    -h|--help) ayuda; exit 0 ;;
    --actual)
        ACTUAL="$(modelo_actual)"
        echo "${ACTUAL:-No hay ningun modelo cargado.}"
        exit 0 ;;
esac

buscar_modelos
case "${1:-}" in
    --listar) listar; exit 0 ;;
    -*) echo "Opcion desconocida: $1 (ver --help)" >&2; exit 2 ;;
    "")
        listar
        read -r -p "Numero o parte del nombre (Enter para salir): " RESPUESTA
        [[ -n "$RESPUESTA" ]] || exit 0
        elegir "$RESPUESTA" ;;
    *) elegir "$1" ;;
esac

ANTERIOR="$(modelo_actual)"
if [[ "$ELEGIDO" == "$ANTERIOR" ]] && curl -fsS --max-time 2 "$URL/health" > /dev/null 2>&1; then
    echo "$(basename "$ELEGIDO") ya esta cargado."
    exit 0
fi
frenar
if arrancar "$ELEGIDO"; then
    anotar "$ELEGIDO"
    exit 0
fi
if [[ -n "$ANTERIOR" && "$ANTERIOR" != "$ELEGIDO" ]]; then
    echo "Vuelvo al anterior."
    frenar
    if arrancar "$ANTERIOR"; then anotar "$ANTERIOR"; fi
fi
exit 1
