#!/usr/bin/env bash
set -euo pipefail

BASE_DIR="/mnt/datos-ia/local-ai"
BIN_DIR="$BASE_DIR/bin"
MODELS_DIR="/mnt/datos-1tb/local-ai-models"
LLAMA_SERVER="$BIN_DIR/llama-server"

export RADV_PERFTEST="nogttspill"
export GGML_VK_VISIBLE_DEVICES="0"
export LLAMA_CACHE="$MODELS_DIR"
export HF_HOME="$MODELS_DIR/.hf"
export TMPDIR="/tmp"
export XDG_CACHE_HOME="/tmp/local-ai-cache"
export MESA_SHADER_CACHE_DIR="/tmp/local-ai-cache/mesa"
export LD_LIBRARY_PATH="$BIN_DIR${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"

MODEL_PATH="${1:-$MODELS_DIR/Qwen3.5-9B-Q4_K_M.gguf}"
CTX="${2:-8192}"
PORT="${3:-8081}"
EXTRA_ARGS=("${@:4}")

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    cat <<HELP
Uso:
  $(basename "$0") [modelo.gguf|ruta] [contexto=8192] [puerto=8081] [flags_extra...]

Descripción:
  Lanza llama-server en modo máximo rendimiento para Minecraft AI
  (Qwen3.5-9B en RX 6700 XT Vulkan0, 100% VRAM, prompt lookup + cache KV).
HELP
    exit 0
fi

if [[ ! -f "$MODEL_PATH" && -f "$MODELS_DIR/$MODEL_PATH" ]]; then
    MODEL_PATH="$MODELS_DIR/$MODEL_PATH"
fi

if [[ ! -f "$MODEL_PATH" ]]; then
    echo "Error: no se encontró el modelo '$MODEL_PATH'." >&2
    exit 1
fi
if [[ ! -x "$LLAMA_SERVER" ]]; then
    echo "Error: no se encuentra ejecutable en $LLAMA_SERVER" >&2
    exit 1
fi

echo "============================================================"
echo "Iniciando llama-server (TURBO Minecraft AI) -> http://127.0.0.1:$PORT"
echo "Modelo:    $MODEL_PATH"
echo "Contexto:  $CTX | 100% VRAM | KV q8_0 | Lookup N-Gram | Hilos CPU: 4"
echo "============================================================"

# Copia de la salida de llama-server en /tmp (RAM) para scripts/juntar-logs.sh
LLAMA_LOG="${LLAMA_LOG:-/tmp/llama-server.log}"
exec > >(tee -a "$LLAMA_LOG") 2>&1
echo "Log de llama-server: $LLAMA_LOG"

exec "$LLAMA_SERVER" \
    -m "$MODEL_PATH" \
    -ngl 99 \
    -fa on \
    -ctk q8_0 \
    -ctv q8_0 \
    -c "$CTX" \
    -np 1 \
    -b 2048 \
    -ub 1024 \
    --cont-batching \
    --cache-ram 2048 \
    --spec-type ngram-mod \
    --spec-ngram-mod-n-max 16 \
    --spec-ngram-mod-n-min 2 \
    -lm none \
    -lzm off \
    --jinja \
    --reasoning-budget 512 \
    -t 4 \
    -tb 4 \
    --temp 0.6 \
    --top-p 0.95 \
    --top-k 20 \
    --min-p 0.0 \
    --presence-penalty 0.0 \
    --repeat-penalty 1.0 \
    --host 127.0.0.1 \
    --port "$PORT" \
    "${EXTRA_ARGS[@]}"