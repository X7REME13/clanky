# Clanky

Un jugador de Minecraft que juega solo. Clanky es un mod de **Fabric 1.20.1** que corre del lado del cliente: camina con [Baritone](https://github.com/cabaletta/baritone), sobrevive con reglas propias y usa un **modelo de lenguaje local** para decidir lo que las reglas no saben resolver, conversar e inventar su historia. No usa servicios en la nube.

## Qué sabe hacer

- **Sobrevivir:** come, cocina, pelea o se cubre, huye de creepers, duerme, y si no tiene cama cava un refugio.
- **Viajar** a unas coordenadas: esquiva zonas donde ya murió, prueba desvíos si se traba y cruza el agua en barco.
- **Obedecer por chat:** `clanky vení`, `clanky talá`, `clanky ve a 100 200`, o un pedido con tus palabras.
- **Atender de a uno:** si dos jugadores le piden algo, le avisa al segundo y lo hace después.
- **Vivir su historia:** si nadie le pide nada por 5 minutos, se va de aventura y guarda recuerdos y lore.
- **Contar lo que hace**, en el chat y en la consola.

## Qué necesita

| | |
|---|---|
| Juego | Minecraft 1.20.1, Fabric Loader, Fabric API y Baritone en `mods/` |
| Java | 17 |
| Modelo | `llama-server` ([llama.cpp](https://github.com/ggml-org/llama.cpp)) en `127.0.0.1:8081` |
| Equipo de referencia | Linux, AMD RX 6700 XT (12 GB de VRAM) y 16 GB de RAM |

Sin el modelo sigue jugando con las reglas, pero no conversa ni entiende pedidos libres.

## Empezar

Los scripts tienen las rutas de la PC donde corre el bot. En otra PC hay que cambiarlas primero: ver [Rutas](docs/CONFIGURACION.md#rutas).

```bash
./scripts/modelo.sh                  # 1. elegir y cargar el modelo
./scripts/compilar-e-instalar.sh     # 2. compilar el mod y copiarlo a mods/
./start-bot-visual.sh                # 3. abrir el juego (o start-bot-headless.sh, sin ventana)
```

Para que obedezca por chat, los jugadores tienen que estar en `chatControllers`, en `clanky_ai_config.json` (`"*"` = cualquiera).

## Documentación

| Documento | Para qué |
|---|---|
| [OPERACION.md](OPERACION.md) | Prenderlo, frenarlo, ver los logs, comandos y problemas comunes |
| [docs/CONFIGURACION.md](docs/CONFIGURACION.md) | Todas las opciones, los archivos de datos y las rutas |
| [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md) | Cómo piensa y cómo está organizado el código |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Compilar, probar y mandar cambios |

## Estado

La 2.0 completó dos viajes en el servidor: unos 3.060 m con una muerte, y 6.753 m en 28 minutos sin morir. Lo que se sumó después (barco, cofres, cocina, túnel, pedidos por chat y modo aventura) tiene tests, pero todavía falta probarlo en el juego.
