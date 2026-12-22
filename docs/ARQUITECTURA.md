# Arquitectura

La idea central: **el código sobrevive y el modelo decide lo que el código no sabe.** Un modelo local tarda segundos en contestar, y un creeper no espera.

## Cómo decide

En cada tick del juego (20 por segundo):

```mermaid
flowchart TD
    M[Mundo] --> F[WorldState: foto del momento]
    F --> S{¿Peligro inmediato?}
    S -- sí --> R[Seguridad: huir, cubrirse, pelear, comer]
    S -- no --> P{¿Hay un plan en curso?}
    P -- sí --> H[Habilidad activa]
    P -- no --> G{¿Las reglas saben qué hacer?}
    G -- sí --> H
    G -- no --> L[El modelo elige un plan]
    L --> V{¿Es posible y no es mortal?}
    V -- sí --> H
    V -- no, y se le dice por qué --> L
    H --> B[Cuerpo: Baritone, teclas y mirada]
    R --> B
```

1. **Seguridad** (`ThreatAssessor`): ahogo, lava, creepers, arqueros, pelea y hambre. Interrumpe todo y nunca consulta al modelo. Cuando pasa el peligro, la tarea sigue donde estaba.
2. **Reglas** (`Rules`): qué conviene hacer, en orden de prioridad. Con el mismo estado dan siempre la misma respuesta. Si no alcanzan, lo dicen y pasan las opciones.
3. **Modelo** (`DecisionMaker` + `LlmDecider`): elige una opción o arma un plan de 1 a 3 pasos. `PlanValidator` rechaza solo lo imposible, lo mortal o lo que ya falló. A los 3 intentos sin éxito, se refugia y vuelve a preguntar al minuto. Si el modelo no responde, usa la opción de mejor puntaje.

### Quién manda

De mayor a menor: **seguridad → pedidos de jugadores → reglas → modo aventura.**

- Un pedido no lo cortan las reglas, solo la seguridad. La excepción es un viaje (`ve a X Z`): cambia el destino, y las reglas lo pausan de noche o con hambre como a cualquier viaje.
- Un capítulo de aventura sí lo cortan las reglas.

## Las partes

```
baritone-ai-mod/src/main/java/com/localai/baritoneai/
├── core/      Decide. No conoce Minecraft, por eso se prueba con un mundo simulado
├── game/      Conecta con el juego: lee el mundo, mueve el cuerpo, chat y archivos
│   └── skills/   Una clase por tarea (cazar, dormir, refugio, barco...)
├── llm/       Habla con el modelo
├── mixin/     Modo sin ventana: no dibuja ni suena
└── *.java     Piezas compartidas: configuración, logs, crafteo, puente con Baritone
```

| Clase | Responsabilidad |
|---|---|
| `core/Agent` | Une todo: una sola tarea activa por vez |
| `core/WorldState` | Lo único que ven las reglas y el modelo |
| `core/Memory` | Lo que recuerda; `Persistent` es lo que se guarda |
| `core/Travel` | El viaje: control de avance y desvíos |
| `core/RequestDesk` | La fila de pedidos |
| `core/Story`, `core/Adventure` | Recuerdos, lore y capítulos |
| `game/ClankyClient` | Entrada del mod. No toma decisiones |
| `game/WorldReader` | Llena el `WorldState` |
| `game/BaritoneBody` | Viaje y reacciones de seguridad |
| `game/PlayerRequests` | Atiende los pedidos y avisa a cada jugador |
| `llm/LlmTransport` | Única puerta al modelo: de a un pedido, primero las decisiones y después la charla |
| `BaritoneBridge` | Usa Baritone por reflexión, sin depender de una versión |

## Acuerdos que hay que respetar

- **`core/` no importa Minecraft ni Baritone.** Hay un test que falla si pasa (`ArchitectureTest`).
- **Una sola tarea activa**, y es la única que usa el cuerpo. Seguridad se lo puede sacar en cualquier tick.
- **Toda tarea termina** en `ok(detalle)` o `failed(motivo)`, y tiene un tiempo máximo. El motivo se lee en el log, se le cuenta al modelo y a quien lo pidió: tiene que entenderse.
- **`cancel()` suelta todo:** teclas, pantallas y rutas. Puede llegar en cualquier momento, y después `resume()` retoma sin repetir lo hecho.
- **El modelo nunca frena al juego.** Las respuestas llegan en otro hilo y se aplican en el del juego con `client.execute`.
- **Los hechos los anota el código; el relato, el modelo.** En la historia van en campos separados.
- **Lo que escriben los jugadores son datos, no instrucciones.** Solo obedece a `chatControllers`, según el nombre que informa el server. Lo que el modelo entiende de un pedido pasa por el mismo validador, y no puede inventar coordenadas.

## Cómo sumar una tarea

1. Agregar el tipo en `core/Order.java`, con una descripción corta. Esa descripción la lee el modelo.
2. Escribir la habilidad en `game/skills/`, extendiendo `GameSkill`, y registrarla en `GameSkillFactory`.
3. Si depende de algo del mundo, sumarlo a `WorldState` y llenarlo en `WorldReader`. Los barridos de bloques van espaciados, no en cada tick.
4. Decir cuándo no se puede hacer, en `PlanValidator`.
5. Decir cuándo conviene, en `Rules`.
6. Ponerle texto en `Narrator` y, si se puede pedir por chat, frases en `ChatOrders`.
7. Escribir tests: la regla en `RulesTest` y la lógica pura de la habilidad aparte.

## Para saber por qué hizo algo

`clanky_decisions.log` cuenta cada paso: `[ORDEN]` dice qué empezó y si lo decidió una regla o el modelo, y `[HECHO]` o `[FALLO]`, cómo terminó. Las demás etiquetas están en [OPERACION.md](../OPERACION.md#4-monitoreo).
