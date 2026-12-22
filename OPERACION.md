# Clanky — Guía de operación

Bot autónomo de Minecraft 1.20.1 (Fabric) que corre 100% del lado del cliente, con un LLM local (llama.cpp + Vulkan) y Baritone.
Servidor: `181.89.181.166:25566` · Cuenta: `ClankyBot` · Disparador de chat: `clanky`.
Repo: `git@github.com:X7REME13/clanky.git` (rama `main`). Todas las opciones: [docs/CONFIGURACION.md](docs/CONFIGURACION.md). Cómo funciona por dentro: [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## 1. Rutas clave

| Qué | Ruta |
|---|---|
| Proyecto | `/mnt/datos-1tb/local-ai-mc/` |
| Código del mod | `/mnt/datos-1tb/local-ai-mc/baritone-ai-mod/` |
| Config en vivo (hot-reload 5s) | `/mnt/datos-1tb/local-ai-mc/clanky_ai_config.json` |
| Log de decisiones | `/mnt/datos-1tb/local-ai-mc/clanky_decisions.log` |
| Lo que aprende el bot (destino, zonas de muerte, rutas, cama, tumba) | `clanky_state.json` |
| Su historia: recuerdos y lore | `clanky_story.json` (no se sube: nombra jugadores) |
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

**Cambiar de modelo** (con el bot prendido):

```bash
./scripts/modelo.sh              # muestra la lista y pregunta
./scripts/modelo.sh qwen3.5      # por parte del nombre, o por número
./scripts/modelo.sh --actual     # cuál está cargado
```

Si el nuevo no arranca, vuelve al anterior. Para sumar uno, copiar el `.gguf` a la carpeta de modelos; su contexto y sus flags van en `scripts/modelos.conf`.

Alternativa liviana (sin swap): `Qwen3.5-9B-Q4_K_M.gguf` en vez del 14B.
El bot le pide al modelo que responda sin razonamiento previo, para que conteste más rápido.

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

Etiquetas útiles de `clanky_decisions.log`:

| Etiqueta | Qué dice |
|---|---|
| `[ORDEN]` | Qué empieza a hacer, y si lo decidió una regla o el modelo |
| `[HECHO]` / `[FALLO]` | Cómo terminó y por qué |
| `[CONSULTA]` / `[DECISION]` | Por qué las reglas no alcanzaron y qué decidió el modelo |
| `[REFLEJO]` | Reacción de seguridad (creeper, arqueros, comer, ahogo) |
| `[TRABA]` / `[VIAJE]` / `[PAUSA]` | Desvíos, rodeos y frenadas del viaje |
| `[COFRE_TRAMPA]` / `[TUNEL]` | Cofre que evitó / por qué dejó de cavar de noche |
| `[VIDA_RESUMEN]` | Al morir: duración, metros ganados, ruta y causa |
| `[AVENTURA]` / `[HISTORIA]` / `[LORE]` | Modo aventura, capítulos que vive y lo que inventa |
| `[CHARLA]` | Lo que dice por su cuenta, haya o no jugadores |
| `[ESTADO]` | Foto cada 30 s |

> Si `zram` pasa de ~5 GiB o la RAM libre baja de ~2 GiB: reiniciar `llama-server` (la caché de prompts se infla con las horas).

## 5. Cómo decide

1. **Seguridad**, en cada tick: lava, ahogo, creeper, arqueros y comer. Interrumpe todo y nunca espera al modelo.
2. **Reglas**: noche, comida, herramientas, cama, tumba y viaje. Hay una sola tarea activa por vez.
3. **Modelo**: cuando las reglas no tienen respuesta final (rutas parejas, traba sin salida, hambre de noche con enemigos). Su plan se ejecuta, salvo que sea imposible o mortal; en ese caso se le dice por qué y decide de nuevo.

### Configuración en vivo (sin recompilar)

Editar `clanky_ai_config.json` (se recarga solo en ≤5 s). Campos principales:

| Campo | Uso |
|---|---|
| `targetX`, `targetZ`, `arrivalRadius` | Destino y a cuántos bloques se considera que llegó |
| `chatControllers` | Jugadores que le pueden dar órdenes por chat (vacío = nadie; `"*"` = cualquiera, como está ahora) |
| `customSystemPrompt`, `persona` | Personalidad en el chat |
| `listenMode` | `all` / `trigger` / `off` (a quién le conversa) |
| `adventureAfterMinutes` | Minutos sin pedidos para que se vaya de aventura (0 = nunca) |
| `narrate`, `narrateSeconds` | Cuenta lo que hace, con esa separación mínima. Siempre en la consola; en el chat, si hay alguien |
| `commentSeconds` | Cada cuánto comenta algo por su cuenta, en promedio (0 = nunca). Siempre en la consola; en el chat, si hay alguien |
| `openChests` | Abre cofres normales que ve por el camino. Nunca los trampa, ni los que tienen mecanismos al lado, ni los que están a menos de 64 m del campamento |
| `waitOutRain` | Con lluvia o tormenta se refugia y avanza cavando, en vez de caminar |
| `tunnelAtNight` | En el refugio, avanza cavando un túnel tapado hacia el destino |
| `autonomousLife` | `false` lo deja quieto |
| `temperature`, `timeoutSeconds`, `topP`, `topK` | Parámetros del LLM |

Un destino pedido por chat o con `/ai goto` queda guardado en `clanky_state.json` y le gana al de la config hasta que se cambie el de la config con el bot prendido.

La carpeta de datos se puede cambiar con `-Dclanky.dir=/otra/carpeta`.

## 6. Comandos dentro del juego

**En la ventana de Clanky:** `/ai status`, `/ai stop`, `/ai resume`, `/ai goto <x> <z>`.

**Por el chat del server** (solo jugadores de `chatControllers`; `"*"` = cualquiera). Siempre nombrándolo:

| Decir `clanky ...` | Qué hace |
|---|---|
| `ve a <x> <z>` · `volve al campamento` | Cambia el destino / vuelve al de la config |
| `veni` · `seguime` | Va hasta vos / te sigue hasta 15 min (te tiene que ver) |
| `para` · `segui` · `estado` | Se queda quieto / sigue con lo suyo / cuenta cómo está |
| `tala` · `pica piedra` · `caza` · `cocina` · `craftea` · `abri el cofre` | Hace esa tarea |
| `dormi` · `refugiate` · `usa el barco` · `subi` · `tumba` | Hace esa tarea |
| Cualquier otra cosa, con tus palabras | El modelo la traduce a hasta 3 tareas; si era charla, contesta |

**De a un pedido por vez:** si otro jugador pide algo mientras está ocupado, le avisa y lo anota; lo hace al terminar, en orden. Quien hizo el pedido activo lo puede cambiar o frenar cuando quiera. `para` dura lo mismo que `adventureAfterMinutes`; para dejarlo quieto sin límite, `/ai stop`.

**Modo aventura:** cuando ya llegó a su destino y pasan 5 minutos sin pedidos, el modelo inventa capítulos y los juega con las mismas tareas de la tabla. La noche, el hambre y las tormentas los cortan. Lo que pasó de verdad lo anota el código; el relato y el lore los escribe el modelo.

Avisa si no puede y por qué, y también cuando termina. La seguridad (creepers, lava, hambre) siempre va primero.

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
git checkout -b mi-rama && git add <archivos> && git commit -m "mensaje" && git push -u origin mi-rama   # y abrir un PR
```

`.gitignore` excluye `.clanky_auth`, `clanky-prism/`, `*.jar`, `build/` y `*.log`.

## 9. Problemas comunes

| Síntoma | Causa / solución |
|---|---|
| `HTTP 503` en las líneas `[LLM]` | El modelo aún carga (~35–60 s). Esperar |
| RAM al límite / swap alto | Reiniciar `llama-server`; usar ctx 8192 o Qwen3.5-9B |
| No obedece por chat | Falta el nombre del jugador en `chatControllers` |
| `LLM` caído | Sigue jugando con las reglas y la opción de mejor puntaje; no chatea |
| Se queda quieto | Mirar el último `[CONSULTA]`, `[FALLO]` o `[ESTADO]` del log |
| `QLocalSocket::setServerName...` al lanzar | Mensaje inofensivo de PrismLauncher |

## 10. Reglas del proyecto

- **Nunca** imprimir, loguear ni subir `.clanky_auth`.
- Builds y cachés siempre en `/tmp` (cero escrituras al SSD `/`).
- Puerto `8081` solo en `127.0.0.1`; mantener `8080` cerrado.
- Cómo mandar cambios: [CONTRIBUTING.md](CONTRIBUTING.md).
