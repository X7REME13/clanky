package com.localai.baritoneai.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * Cuenta en el chat, con frases armadas, que esta haciendo el bot y por que. No usa el modelo: sale al instante.
 * Guarda un solo aviso pendiente (el mas nuevo de mayor prioridad) y no repite el mismo tema enseguida.
 */
public class Narrator implements AgentListener {
    /** Un aviso viejo ya no es "lo que estoy haciendo". */
    static final long STALE_MS = 25_000L;
    static final long SAME_TOPIC_MS = 180_000L;

    private record Pending(String topic, int priority, String text, long ms) {}

    private final IntUnaryOperator random;
    private final Map<String, Long> saidMs = new HashMap<>();
    private Pending pending;
    private long nowMs;
    private long lastMs = Long.MIN_VALUE / 2;

    /** @param random recibe n y devuelve un entero de 0 a n-1 */
    public Narrator(IntUnaryOperator random) {
        this.random = random;
    }

    public void reset() {
        pending = null;
        saidMs.clear();
    }

    /** Hora del tick actual; llamar antes de agent.tick. */
    public void setNow(long nowMs) {
        this.nowMs = nowMs;
    }

    /** Lo proximo para decir, o null. gapMs: separacion minima entre avisos. */
    public String poll(long gapMs) {
        if (pending == null) return null;
        if (nowMs - pending.ms() > STALE_MS) {
            pending = null;
            return null;
        }
        if (nowMs - lastMs < gapMs) return null;
        String text = pending.text();
        saidMs.put(pending.topic(), nowMs);
        lastMs = nowMs;
        pending = null;
        return text;
    }

    /** Aviso puntual de una habilidad. */
    public void note(String topic, String text) {
        offer(topic, 2, text);
    }

    private void offer(String topic, int priority, String text) {
        if (text == null || text.isBlank()) return;
        Long said = saidMs.get(topic);
        if (said != null && nowMs - said < SAME_TOPIC_MS) return;
        if (pending != null && pending.priority() > priority && nowMs - pending.ms() <= STALE_MS) return;
        pending = new Pending(topic, priority, text, nowMs);
    }

    private String pick(String... options) {
        return options[random.applyAsInt(options.length)];
    }

    @Override
    public void onStart(Order o, boolean fromModel, String why) {
        String doing = doing(o);
        if (doing.isEmpty()) return;
        String because = why == null || why.isBlank() ? "" : (fromModel ? ". " : ": ") + why;
        String text = fromModel
                ? pick("lo pense un poco: ", "a ver, decidi esto: ", "cambio de plan: ") + doing + because
                : pick("", "bueno, ", "ahora ") + doing + because;
        offer("hago:" + o.type(), fromModel ? 3 : 1, text);
    }

    @Override
    public void onFinish(Order o, SkillResult r) {
        String topic = "termine:" + o.type() + r.isOk();
        if (r.isOk()) {
            String text = switch (o.type()) {
                case CAZAR -> pick("listo, consegui comida", "ya tengo para comer un rato");
                case COFRE -> "abri un cofre: " + r.reason();
                case CRAFTEAR -> pick("listo, me hice herramientas", "ya fabrique lo que me faltaba");
                case DORMIR -> pick("buen dia, dormi bien", "ya amanecio, a seguir");
                case MADERA, PIEDRA, MINAR, COCINAR, BARCO -> "listo, " + r.reason();
                case REFUGIO -> "sali del refugio" + (r.reason().isBlank() ? "" : ": " + r.reason());
                case TUMBA -> "recupere mis cosas de la tumba";
                default -> "";
            };
            offer(topic, 2, text);
            return;
        }
        String text = switch (o.type()) {
            case VIAJAR, VIAJAR_ROMPIENDO -> pick("me trabe en el camino, busco otra vuelta", "por aca no se puede pasar, pienso otra ruta");
            case ESPERAR, CRAFTEAR -> "";
            default -> "no pude " + infinitive(o.type()) + ": " + r.reason();
        };
        offer(topic, 2, text);
    }

    @Override
    public void onReaction(Reaction r) {
        String who = r.threat() == null ? "algo" : r.threat().name();
        String text = switch (r.kind()) {
            case FLEE -> pick("me corro, " + r.why(), "uh, " + r.why() + ", me alejo");
            case COVER -> pick("me cubro, " + r.why(), who + " me esta tirando, busco reparo");
            case FIGHT -> pick("me peleo con " + who, who + " encima, le entro");
            case EAT -> pick("paro a comer algo, " + r.why(), "me como algo, " + r.why());
            case SWIM_UP -> pick("me estoy ahogando, salgo", "a nadar, necesito salir de aca");
            default -> "";
        };
        if (r.kind() == Reaction.Kind.SWIM_UP && r.why().contains("lava")) text = "LAVA, salgo ya";
        offer("reflejo:" + r.kind(), r.kind() == Reaction.Kind.EAT ? 1 : 4, text);
    }

    /** Lo que hace con una orden, en primera persona. */
    public static String doing(Order o) {
        return switch (o.type()) {
            case VIAJAR -> "voy caminando para el campamento";
            case VIAJAR_ROMPIENDO -> "me abro paso rompiendo lo que haga falta";
            case CAZAR -> "voy a cazar" + (o.arg().isEmpty() ? "" : " (" + plain(o.arg()) + ")");
            case COFRE -> "veo un cofre normal, voy a mirar que tiene";
            case COCINAR -> "me pongo a cocinar";
            case BARCO -> "hay mucha agua adelante, cruzo en barco";
            case MADERA -> "voy a talar unos arboles";
            case PIEDRA -> "voy a picar piedra";
            case MINAR -> "voy a picar " + plain(o.arg());
            case CRAFTEAR -> "me pongo a fabricar herramientas";
            case DORMIR -> "me voy a dormir";
            case MARCAR_CAMA -> "toco esta cama para reaparecer aca";
            case REFUGIO -> "cavo un refugio y me tapo";
            case TUMBA -> "voy a buscar las cosas de mi tumba";
            case ACOMPANAR -> "sigo a " + o.arg();
            case SUBIR -> "salgo a la superficie";
            case ESPERAR -> "";
        };
    }

    /** Respuesta a quien lo pidio, al terminar. */
    public static String report(Order o, SkillResult r) {
        if (r.isOk()) return "listo" + (r.reason().isBlank() || o.isTravel() ? "" : ", " + r.reason());
        return o.isTravel() ? "no pude llegar" : "no pude " + infinitive(o.type()) + ": " + r.reason();
    }

    private static String infinitive(Order.Type t) {
        return switch (t) {
            case CAZAR -> "cazar";
            case COFRE -> "abrir el cofre";
            case COCINAR -> "cocinar";
            case BARCO -> "cruzar en barco";
            case MADERA -> "talar";
            case PIEDRA, MINAR -> "picar";
            case DORMIR -> "dormir";
            case MARCAR_CAMA -> "usar la cama";
            case REFUGIO -> "armar el refugio";
            case TUMBA -> "recuperar la tumba";
            case ACOMPANAR -> "seguirte";
            case SUBIR -> "salir a la superficie";
            default -> "hacer eso";
        };
    }

    /** "minecraft:oak_log" -> "oak log". */
    static String plain(String id) {
        return id.substring(id.indexOf(':') + 1).replace('_', ' ');
    }

    /** Temas que se pueden contar; para que un test avise si una orden nueva quedo sin texto. */
    static List<Order.Type> silent() {
        return List.of(Order.Type.ESPERAR);
    }
}
