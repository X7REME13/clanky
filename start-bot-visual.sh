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
echo "Iniciando a '$BOT_NAME' en modo VISUAL (GPU real, ventana 1280x720)"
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
    -e 's/^MinecraftWinWidth=.*/MinecraftWinWidth=1280/' \
    -e 's/^MinecraftWinHeight=.*/MinecraftWinHeight=720/' \
    "$CFG"
sed -i \
    -e 's/^overrideWidth:.*/overrideWidth:1280/' \
    -e 's/^overrideHeight:.*/overrideHeight:720/' \
    -e 's/^maxFps:.*/maxFps:60/' \
    -e 's/^renderDistance:.*/renderDistance:10/' \
    -e 's/^graphicsMode:.*/graphicsMode:1/' \
    -e 's/^pauseOnLostFocus:.*/pauseOnLostFocus:false/' \
    "$OPTS"

export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"
export DISPLAY="${DISPLAY:-:0}"
export WAYLAND_DISPLAY="${WAYLAND_DISPLAY:-wayland-1}"
export DBUS_SESSION_BUS_ADDRESS="${DBUS_SESSION_BUS_ADDRESS:-unix:path=$XDG_RUNTIME_DIR/bus}"
unset LIBGL_ALWAYS_SOFTWARE GALLIUM_DRIVER MESA_GL_VERSION_OVERRIDE QT_QPA_PLATFORM

exec env JAVA_TOOL_OPTIONS="-Dbaritoneai.bot=true" \
    TMPDIR=/tmp \
    XDG_CACHE_HOME=/tmp/clanky-cache \
    MESA_SHADER_CACHE_DIR=/tmp/clanky-cache/mesa \
    "$PRISM_BIN" \
    --dir "$PRISM_DIR" \
    --launch ClankyBot \
    --offline "$BOT_NAME" \
    --server "$SERVER_ADDR"
