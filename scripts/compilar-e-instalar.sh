#!/usr/bin/env bash
# Compila el mod (con el Gradle wrapper del repo) y lo instala en la carpeta mods/ del bot.
# Uso: ./scripts/compilar-e-instalar.sh [--solo-compilar] [--sin-tests] [--mantener-cache]
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MOD_DIR="$PROJECT_DIR/baritone-ai-mod"

# Rutas de la PC Linux (se pueden pisar con variables de entorno)
JAVA_HOME="${JAVA_HOME_CLANKY:-/mnt/datos-1tb/local-ai-mc/clanky-prism/java/java-runtime-gamma}"
MODS_DIR="${MODS_DIR:-/mnt/datos-1tb/local-ai-mc/clanky-prism/instances/ClankyBot/.minecraft/mods}"
# Cache de Gradle en /tmp (RAM): cero escrituras de dependencias al SSD
GRADLE_HOME_TMP="${GRADLE_HOME_TMP:-/tmp/gradle-home}"

INSTALAR=1
TAREA=build
MANTENER_CACHE=0
for arg in "$@"; do
    case "$arg" in
        --solo-compilar)  INSTALAR=0 ;;
        --sin-tests)      TAREA=assemble ;;
        --mantener-cache) MANTENER_CACHE=1 ;;
        -h|--help)
            cat <<HELP
Uso: $(basename "$0") [opciones]

Compila baritone-ai-mod y copia el jar a la carpeta mods/ del bot, borrando el jar viejo.

Opciones:
  --solo-compilar   compila y corre los tests, pero no instala
  --sin-tests       compila sin correr los tests (mas rapido)
  --mantener-cache  no borra $GRADLE_HOME_TMP al terminar (la proxima compilacion es mas rapida)

Variables opcionales: JAVA_HOME_CLANKY, MODS_DIR, GRADLE_HOME_TMP.
Despues de instalar hay que reiniciar el bot para que cargue el jar nuevo.
HELP
            exit 0 ;;
        *) echo "Opcion desconocida: $arg (ver --help)" >&2; exit 2 ;;
    esac
done

if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
    echo "Error: no encuentro Java en $JAVA_HOME (definir JAVA_HOME_CLANKY con un JDK 17)." >&2
    exit 1
fi
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
export GRADLE_USER_HOME="$GRADLE_HOME_TMP"
export TMPDIR=/tmp

if [[ "$MANTENER_CACHE" -eq 0 ]]; then
    trap 'rm -rf "$GRADLE_HOME_TMP"' EXIT
fi

VERSION="$(sed -n 's/^mod_version=//p' "$MOD_DIR/gradle.properties" | tr -d '\r[:space:]')"
if [[ -z "$VERSION" ]]; then
    echo "Error: no encuentro mod_version en gradle.properties." >&2
    exit 1
fi

echo "============================================================"
echo "Compilando baritone-ai $VERSION ($TAREA)"
echo "Java: $("$JAVA_HOME/bin/java" -version 2>&1 | head -n 1)"
echo "============================================================"

cd "$MOD_DIR"
bash ./gradlew "$TAREA" --no-daemon --console=plain

JAR="$MOD_DIR/build/libs/baritone-ai-$VERSION.jar"
if [[ ! -f "$JAR" ]]; then
    echo "Error: la compilacion termino pero no aparece $JAR" >&2
    exit 1
fi
echo "Jar listo: $JAR"

if [[ "$INSTALAR" -eq 0 ]]; then
    echo "(--solo-compilar: no se instalo)"
    exit 0
fi

if [[ ! -d "$MODS_DIR" ]]; then
    echo "Error: no existe la carpeta de mods $MODS_DIR (definir MODS_DIR)." >&2
    exit 1
fi

shopt -s nullglob
VIEJOS=("$MODS_DIR"/baritone-ai-*.jar)
shopt -u nullglob
for viejo in "${VIEJOS[@]}"; do
    echo "Borrando jar viejo: $(basename "$viejo")"
    rm -f "$viejo"
done
cp "$JAR" "$MODS_DIR/"
echo "Instalado: $MODS_DIR/$(basename "$JAR")"

if pgrep -x java >/dev/null 2>&1; then
    echo "OJO: hay un Minecraft corriendo. Reinicia el bot para que cargue la version $VERSION"
    echo "     (en el log tiene que aparecer [INICIO] v$VERSION)."
fi
