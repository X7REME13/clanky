#!/usr/bin/env bash
set -euo pipefail

BASE_DIR="/mnt/datos-ia/local-ai"
BIN_DIR="$BASE_DIR/bin"
MODEL_PATH="$BASE_DIR/models/gemma-4-26B-A4B-it-qat-UD-Q4_K_XL.gguf"
LLAMA_SERVER="$BIN_DIR/llama-server"

export RADV_PERFTEST="nogttspill"
export GGML_VK_VISIBLE_DEVICES="0"
export TMPDIR="/tmp"
export XDG_CACHE_HOME="/tmp/local-ai-cache"
export MESA_SHADER_CACHE_DIR="/tmp/local-ai-cache/mesa"
export LD_LIBRARY_PATH="$BIN_DIR${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"

N_CPU_MOE="${1:-12}"
CTX="${2:-8192}"
PORT="${3:-8081}"

echo "============================================================"
echo "Iniciando Gemma 4 26B-A4B (Minecraft AI) -> http://127.0.0.1:$PORT"
echo "Modelo:    $MODEL_PATH"
echo "n_cpu_moe: $N_CPU_MOE | Contexto: $CTX | KV: q8_0 | Reasoning budget: 0"
echo "Cache/TMP: /tmp (RAM tmpfs) — cero escrituras en SSD"
echo "============================================================"

# Copia de la salida de llama-server en /tmp (RAM) para scripts/juntar-logs.sh
LLAMA_LOG="${LLAMA_LOG:-/tmp/llama-server.log}"
exec > >(tee -a "$LLAMA_LOG") 2>&1
echo "Log de llama-server: $LLAMA_LOG"

exec "$LLAMA_SERVER" \
  -m "$MODEL_PATH" \
  -ngl 99 -fa on -ctk q8_0 -ctv q8_0 \
  -c "$CTX" -np 1 -b 1024 -ub 1024 \
  -lm none -lzm off \
  --n-cpu-moe "$N_CPU_MOE" \
  --jinja --reasoning-budget 4096 \
  --reasoning-budget-message "He pensado suficiente, paso a dar la respuesta final." \
  -t 4 -tb 4 \
  --host 127.0.0.1 --port "$PORT"


