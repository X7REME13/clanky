#!/usr/bin/env bash
set -euo pipefail

SERVER_ADDR="${1:-181.89.181.166:25566}"
BOT_NAME="${2:-ClankyBot}"
PRISM_DIR="/mnt/datos-1tb/local-ai-mc/clanky-prism"
PRISM_BIN="/home/x7rem13/Applications/PrismLauncher-Linux-OFICIAL.AppImage"
LLM_HEALTH="http://127.0.0.1:8081/health"

if ! curl -fsS --max-time 3 "$LLM_HEALTH" >/dev/null 2>&1; then
    echo "Error: llama-server no está respondiendo en $LLM_HEALTH." >&2
    echo "Lánzalo primero con: /mnt/datos-ia/local-ai/run-minecraft-ai.sh" >&2
    exit 1
fi

echo "============================================================"
echo "Iniciando a '$BOT_NAME' en modo 100% HEADLESS (0 MB VRAM)"
echo "Servidor: $SERVER_ADDR"
echo "Instancia: $PRISM_DIR/instances/ClankyBot"
echo "============================================================"

mkdir -p /tmp/clanky-baritone /tmp/clanky-cache/mesa
BARITONE_DIR="$PRISM_DIR/instances/ClankyBot/.minecraft/baritone"
if [ ! -L "$BARITONE_DIR" ]; then
    rm -rf "$BARITONE_DIR"
    ln -s /tmp/clanky-baritone "$BARITONE_DIR"
fi

CFG="$PRISM_DIR/instances/ClankyBot/instance.cfg"
OPTS="$PRISM_DIR/instances/ClankyBot/.minecraft/options.txt"
sed -i \
    -e 's/^MinecraftWinWidth=.*/MinecraftWinWidth=320/' \
    -e 's/^MinecraftWinHeight=.*/MinecraftWinHeight=240/' \
    "$CFG"
sed -i \
    -e 's/^overrideWidth:.*/overrideWidth:320/' \
    -e 's/^overrideHeight:.*/overrideHeight:240/' \
    -e 's/^maxFps:.*/maxFps:10/' \
    -e 's/^renderDistance:.*/renderDistance:4/' \
    -e 's/^graphicsMode:.*/graphicsMode:0/' \
    -e 's/^pauseOnLostFocus:.*/pauseOnLostFocus:false/' \
    "$OPTS"

exec gamescope --backend headless -W 320 -H 240 -r 10 -- \
    env LIBGL_ALWAYS_SOFTWARE=1 \
        GALLIUM_DRIVER=llvmpipe \
        MESA_GL_VERSION_OVERRIDE=4.5 \
        JAVA_TOOL_OPTIONS="-Dbaritoneai.headless=true -Dbaritoneai.bot=true" \
        QT_QPA_PLATFORM=offscreen \
        TMPDIR=/tmp \
        XDG_CACHE_HOME=/tmp/clanky-cache \
        MESA_SHADER_CACHE_DIR=/tmp/clanky-cache/mesa \
        "$PRISM_BIN" \
        --dir "$PRISM_DIR" \
        --launch ClankyBot \
        --offline "$BOT_NAME" \
        --server "$SERVER_ADDR"
