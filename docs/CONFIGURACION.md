# Configuración

Todo está en `clanky_ai_config.json`. El bot lo relee solo en menos de 5 segundos, sin reiniciar. Al arrancar lo reescribe para agregar las opciones que falten. Si el archivo queda mal escrito, no lo toca: sigue con la última copia buena (`clanky_ai_config.json.bak`) hasta que se corrija. Si no hay copia, arranca y se queda quieto.

La columna *Por defecto* es el valor que usa si la opción no está en el archivo.

## Viaje

| Opción | Por defecto | Qué hace |
|---|---|---|
| `targetX`, `targetZ` | `0`, `3000` | Destino |
| `arrivalRadius` | `24` | A cuántos bloques se considera que llegó (4 a 200) |
| `waitOutRain` | `true` | Con lluvia o tormenta se refugia en vez de caminar |
| `tunnelAtNight` | `true` | En el refugio, avanza cavando un túnel tapado |
| `openChests` | `true` | Abre cofres normales. Nunca los trampa ni los que están a menos de 64 m del destino |
| `autonomousLife` | `true` | `false` lo deja quieto: no viaja, no se defiende y no cumple pedidos |

Un destino pedido por chat o con `/ai goto` se guarda en `clanky_state.json` y le gana al de este archivo. Cambiar el de este archivo con el bot prendido vuelve a imponerlo.

> Fuera de esos 64 m, Clanky no puede saber si un cofre es de otro jugador.

## Chat y pedidos

| Opción | Por defecto | Qué hace |
|---|---|---|
| `chatControllers` | `[]` | Quiénes le pueden dar órdenes. Vacío = nadie; `["*"]` = cualquiera |
| `triggerWord` | `clanky` | Palabra con la que se lo llama (también responde a su nombre de jugador) |
| `listenMode` | `all` | A quién le conversa: `all` = a todos, `trigger` = solo si lo nombran, `off` = a nadie. Las órdenes funcionan siempre |
| `autoReact` | `true` | `false` = no contesta charla |
| `sendToServerChat` | `true` | `false` = no escribe nada en el chat del server |
| `chatCooldownSeconds` | `5` | Separación mínima entre respuestas de charla |
| `joinGreeting` | `Shallom` | Saludo cuando entra un jugador. Vacío = no saluda |
| `joinGreetingDelaySeconds` | `10` | Cuánto espera para saludar |

## Personalidad e historia

| Opción | Por defecto | Qué hace |
|---|---|---|
| `customSystemPrompt` | vacío | Personalidad, con tus palabras. Si tiene texto, reemplaza a `persona` |
| `persona` | `realista` | `realista`, `explorador`, `guardaespaldas`, `caotico` o `normal` |
| `adventureAfterMinutes` | `5` | Minutos sin pedidos para irse de aventura, una vez que llegó a su destino. `0` = nunca. También es lo que dura `clanky pará` |
| `narrate`, `narrateSeconds` | `true`, `20` | Cuenta lo que hace, con esa separación mínima (5 a 600) |
| `commentSeconds` | `240` | Cada cuánto comenta algo, en promedio. `0` = nunca; el mínimo es 60 |

Lo que dice por su cuenta sale siempre en la consola. Al chat va solo si hay otro jugador conectado.

## Modelo

| Opción | Por defecto | Qué hace |
|---|---|---|
| `endpoint` | `http://127.0.0.1:8081/v1/chat/completions` | Dirección de `llama-server` |
| `model` | `Qwen3.5-9B-Q4_K_M.gguf` | Nombre que se manda en cada pedido. **No cambia el modelo cargado:** para eso está `scripts/modelo.sh`, que lo actualiza solo |
| `temperature` | `0.65` | Más alto = más creativo e impredecible |
| `topP`, `topK` | `0`, `0` | `0` = usar los valores del script de `llama-server` |
| `timeoutSeconds` | `20` | Cuánto espera cada respuesta |
| `logFullPrompts` | `false` | Muestra en la consola cada pedido y respuesta completos |

`maxTokens` figura en el archivo pero no se usa: cada tipo de pedido tiene su propio límite en el código.

El contexto y los flags de cada modelo van en `scripts/modelos.conf`.

## Archivos de datos

Están en la carpeta del proyecto. Conviene editarlos con el bot apagado, porque los reescribe mientras juega.

| Archivo | Qué guarda | ¿Va al repo? |
|---|---|---|
| `clanky_ai_config.json` | Esta configuración | Sí |
| `clanky_ai_config.json.bak` | Última configuración que se pudo leer. La escribe el bot | No |
| `clanky_state.json` | Destino pedido, pausa, zonas de muerte, rutas, última cama, tumba y cofres ya abiertos | No |
| `clanky_story.json` | Recuerdos, lore, biomas conocidos y quiénes le pidieron cosas | No: nombra jugadores |
| `clanky_decisions.log` | Qué hizo y por qué | Sí, cuando alguien lo sube para revisarlo |
| `.clanky_auth` | Contraseña de EasyAuth | **Nunca** |

Borrar `clanky_state.json` o `clanky_story.json` con el bot apagado lo hace empezar de cero en eso. Los `clanky_memory.json`, `clanky_graves.json` y `clanky_rl.json` que puedan quedar son de la versión 1 y ya no se leen.

## Rutas

| Qué | Dónde se cambia |
|---|---|
| Carpeta de datos del bot | `-Dclanky.dir=/otra/carpeta`, en `JAVA_TOOL_OPTIONS` de `start-bot-*.sh` |
| Instancia de Prism, servidor y cuenta | Al principio de `start-bot-*.sh`. Servidor y cuenta también se pasan como argumentos |
| `mods/` y Java para compilar | Variables `MODS_DIR` y `JAVA_HOME_CLANKY` de `compilar-e-instalar.sh` |
| Carpetas de modelos | Variable `MODELS_DIRS` de `modelo.sh` (separadas con `:`) |
| `llama-server` | Al principio de `run-minecraft-ai.sh` |

Opciones de Java que prenden al bot: `-Dbaritoneai.bot=true`. Con `-Dbaritoneai.headless=true` además no dibuja el mundo ni usa sonido. Sin ninguna de las dos, el mod queda cargado pero no juega.
