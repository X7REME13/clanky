# Cómo contribuir

No hace falta tener el juego ni el modelo para trabajar en el código: compila y se prueba en cualquier PC con JDK 17.

## Compilar y probar

```bash
cd baritone-ai-mod
./gradlew build            # en Windows: .\gradlew.bat build
```

Compila, corre los tests y deja el jar en `build/libs/`. Para correr solo una parte:

```bash
./gradlew test --tests 'com.localai.baritoneai.core.*'
```

Los tests de `core/` juegan partidas completas en un mundo simulado (`SimWorld`), en segundos: viajes, noches, trabas, muertes y modo aventura. GitHub Actions corre el mismo `build` en cada PR.

Lo que toca el juego de verdad (barco, refugio, cofres...) solo se puede confirmar jugando.

## Mandar un cambio

1. **Una rama propia desde `main`.** No se pushea directo a `main`.
2. **Tests** para lo que cambie de comportamiento, y el `build` en verde.
3. **Commits en español**, con prefijo: `feat:`, `fix:`, `perf:`, `docs:` o `chore:`.
4. **Subir `mod_version`** en `baritone-ai-mod/gradle.properties` si cambia lo que hace el bot.
5. **Un PR contra `main`**, con revisión pedida a **X7REME13**. Tiene que decir qué cambia, qué se probó y **qué mirar en el juego**.
6. **La documentación va en el mismo PR:** opciones nuevas en `docs/CONFIGURACION.md`; comandos y etiquetas del log en `OPERACION.md`.

Antes de tocar las decisiones o sumar una tarea, leer [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## Qué no subir

El repo es público.

- `.clanky_auth` ni ninguna contraseña. Tampoco imprimirla en logs.
- `clanky_state.json` y `clanky_story.json`.
- Jars, mundos y la carpeta `clanky-prism/`.
- Ojo con los logs: tienen chat, nombres de jugadores y coordenadas. `scripts/juntar-logs.sh` tapa la contraseña, pero no eso.

## Reportar un problema

Correr `./scripts/juntar-logs.sh` y contar qué hizo el bot, qué se esperaba y a qué hora. El archivo que arma conviene pasarlo en privado.

## Límites a tener en cuenta

- **Hardware:** 12 GB de VRAM y 16 GB de RAM, con un solo pedido al modelo por vez. Los prompts tienen que ser cortos.
- **Minecraft 1.20.1.** La versión de Baritone puede variar: se usa por reflexión y hay que tolerar que falte algo.
