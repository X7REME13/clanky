# Clanky — Guía de operación

Bot autónomo de Minecraft 1.20.1 (Fabric) que corre 100% del lado del cliente, con un LLM local (llama.cpp + Vulkan) y Baritone.
Servidor: `181.89.181.166:25566` · Cuenta: `ClankyBot` · Disparador de chat: `clanky`.
Repo: `git@github.com:X7REME13/clanky.git` (rama `main`).

## 1. Rutas clave

| Qué | Ruta |
|---|---|
| Proyecto | `/mnt/datos-1tb/local-ai-mc/` |
| Código del mod | `/mnt/datos-1tb/local-ai-mc/baritone-ai-mod/` |
| Config en vivo (hot-reload 5s) | `/mnt/datos-1tb/local-ai-mc/clanky_ai_config.json` |
| Log de decisiones | `/mnt/datos-1tb/local-ai-mc/clanky_decisions.log` |
| Memorias / tumbas / RL | `clanky_memory.json` · `clanky_graves.json` · `clanky_rl.json` |
| Instancia del bot | `/mnt/datos-1tb/local-ai-mc/clanky-prism/instances/ClankyBot/` |
| Modelos GGUF | `/mnt/datos-1tb/local-ai-models/` |
| Script del LLM | `/mnt/datos-ia/local-ai/run-minecraft-ai.sh` |
| Secreto EasyAuth | `.clanky_auth` (**nunca** subir ni imprimir) |

## 2. Levantar todo (orden importante: primero el LLM)

```bash
# 1) LLM local en 127.0.0.1:8081 (Qwen3-14B, 8192 ctx, 6 hilos)
/mnt/datos-ia/local-ai/run-minecraft-ai.sh \
  /mnt/datos-1tb/local-ai-models/Qwen3-14B-Q4_K_M.gguf 8192 8081 -t 6 -tb 6

# 2) Esperar a que responda
curl -fsS http://127.0.0.1:8081/health        # -> {"status":"ok"}

# 3) Bot con ventana (GPU)
/mnt/datos-1tb/local-ai-mc/start-bot-visual.sh
#    o sin ventana (0 VRAM):
/mnt/datos-1tb/local-ai-mc/start-bot-headless.sh
```

Alternativa liviana (sin swap): `Qwen3.5-9B-Q4_K_M.gguf` en vez del 14B.
El script del LLM usa `--reasoning-budget 512` (razonamiento nativo; el JSON del bot lo habilita con `enableThinking`).

## 3. Detener / reiniciar

```bash
pkill -x java            # solo el bot (Minecraft)
pkill -x llama-server    # solo el LLM
```

Reiniciar solo el LLM en caliente no desconecta al bot: este reintenta cada ciclo hasta que vuelva el `200`.

## 4. Monitoreo

```bash
tail -f /mnt/datos-1tb/local-ai-mc/clanky_decisions.log   # qué decide y por qué
free -h; zramctl                                          # RAM / swap
rocm-smi --showmeminfo vram                               # VRAM
```

Logs reales (todo lo del mod tambien sale por consola, con hora e hilo):

```bash
tail -f clanky-prism/instances/ClankyBot/.minecraft/logs/latest.log | grep "\[Clanky\]"
tail -f /tmp/llama-server.log                 # salida de llama-server (la copian los scripts run-minecraft-*)
./scripts/juntar-logs.sh                      # arma /tmp/clanky-logs-FECHA.tar.gz sin la contrasena
```

Areas en consola: `[BARITONE]` (cada comando y quien lo mando), `[LLM]` (pedido, respuesta, tokens), `[ESTADO]` (cada 30 s), `[INTERACCION]`, `[CHAT_IN]`, `[FEEDBACK]`, `[CONFIG]`. Con `"logFullPrompts": true` en la config tambien imprime el prompt completo.

Etiquetas útiles del log: `[PLAN]`, `[PENSAMIENTO]`, `[RL]`, `[CHECKPOINT]`, `[MUERTE]`, `[MEMORIA]`, `[TUMBA]`, `[ANTI-BUCLE]`.

> Si `zram` pasa de ~5 GiB o la RAM libre baja de ~2 GiB: reiniciar `llama-server` (la caché de prompts se infla con las horas).

## 5. Cambiar comportamiento en vivo (sin recompilar)

Editar `clanky_ai_config.json` (se recarga solo en ≤5s). Campos principales:

| Campo | Uso |
|---|---|
| `mainGoal`, `shortTermGoal`, `mediumTermGoal`, `longTermPlan` | Jerarquía de objetivos (siempre inyectada) |
| `customSystemPrompt` | Personalidad + reglas de decisión |
| `listenMode` | `all` / `trigger` / `off` (a quién responde en chat) |
| `lifeCycleSeconds` / `walkingCycleSeconds` | Frecuencia de decisión quieto / caminando |
| `temperature`, `maxTokens`, `timeoutSeconds` | Parámetros del LLM |
| `enableThinking`, `reasoningBudget` | Razonamiento nativo |
| *(casa)* | Ya no va acá: el bot la guarda en `clanky_state.json` (se actualiza sola a la última cama; `/ai sethome` o `clanky casa aqui` para fijarla) |

El objetivo del RL (X=0, Z=3000) se persiste en `clanky_rl.json` (`targetX`, `targetZ`).

## 6. Comandos dentro del juego

**En la ventana de Clanky** (`/ai ...`):

| Comando | Efecto |
|---|---|
| `/ai <orden libre>` | Se la pasa al LLM |
| `/ai stop` | Frena todo al instante |
| `/ai status` · `/ai goals` | Estado y objetivos |
| `/ai goal\|short\|medium\|long <texto>` | Cambia objetivos |
| `/ai interact sleep` | Dormir en cama cercana (checkpoint) |
| `/ai grave` | Ir a recuperar tumba (YIGD) |
| `/ai chest` | Guardar sobrantes en cofre cercano |
| `/ai sethome` · `/ai clearhome` · `/ai buildhouse` | Casa |
| `/ai mem` · `mem up\|down\|del <id>` · `mem add <texto>` | Memorias con voto |
| `/ai dangers` · `/ai cleardangers` | Zonas de muerte |
| `/ai persona <nombre>` · `/ai listen <modo>` · `/ai life on\|off` | Ajustes |

**Por el chat del server** (decir `clanky ...`): `dormi`, `tumba`, `cofre`, `ven`, `quieto`, `objetivo <texto>`, `casa aqui`, `sin casa`, `arma casa`, `persona <x>`, `vida on|off`.

## 7. Compilar y desplegar el mod

```bash
cd /mnt/datos-1tb/local-ai-mc
git pull
./scripts/compilar-e-instalar.sh            # compila, corre tests e instala en mods/
./scripts/compilar-e-instalar.sh --sin-tests   # mas rapido
./scripts/compilar-e-instalar.sh --solo-compilar
```

El script usa el Gradle wrapper del repo y deja la cache de Gradle en `/tmp` (la borra al terminar salvo `--mantener-cache`). Borra el `baritone-ai-*.jar` viejo de `mods/` y copia el nuevo. Antes de compilar una version nueva, subir `mod_version` en `baritone-ai-mod/gradle.properties`.

Reiniciar el bot para cargar el jar nuevo. Verificar que **no** haya jars `baritone` en la carpeta `mods/` de tu instancia personal de CurseForge.

## 8. Git

```bash
cd /mnt/datos-1tb/local-ai-mc
git add -A && git commit -m "mensaje" && git push origin main
```

`.gitignore` excluye `.clanky_auth`, `clanky-prism/`, `*.jar`, `build/` y `*.log`.

## 9. Problemas comunes

| Síntoma | Causa / solución |
|---|---|
| `LLM_ERR HTTP 503` | El modelo aún carga (~35–60 s). Esperar |
| RAM al límite / swap alto | Reiniciar `llama-server`; usar ctx 8192 o Qwen3.5-9B |
| No responde a `/ai ...` | Está procesando el turno del LLM; usar `/ai stop` o `/ai interact ...` |
| Repite el mismo comando | Anti-bucle lo corta; revisar prompt/objetivos |
| Respawnea siempre en cueva | Romper esa cama; el auto-checkpoint solo guarda en `Y>=58` |
| `QLocalSocket::setServerName...` al lanzar | Mensaje inofensivo de PrismLauncher |

## 10. Reglas del proyecto

- **Nunca** imprimir, loguear ni subir `.clanky_auth`.
- Builds y cachés siempre en `/tmp` (cero escrituras al SSD `/`).
- Puerto `8081` solo en `127.0.0.1`; mantener `8080` cerrado.
