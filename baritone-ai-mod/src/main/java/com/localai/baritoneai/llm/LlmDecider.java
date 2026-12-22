package com.localai.baritoneai.llm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.localai.baritoneai.core.Advisor;
import com.localai.baritoneai.core.Animal;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Option;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.RoutePlanner;
import com.localai.baritoneai.core.Threat;
import com.localai.baritoneai.core.WorldState;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** El modelo como Advisor: prompt corto, respuesta con esquema. */
public class LlmDecider implements Advisor {
    static final int MAX_TOKENS = 300;
    private static final int MAX_STEPS = 3;

    private final LlmTransport transport;

    public LlmDecider(LlmTransport transport) {
        this.transport = transport;
    }

    @Override
    public CompletableFuture<Advice> ask(Question q) {
        try {
            // El prompt se arma aca, en el hilo del juego: WorldState y Memory no se leen desde otro hilo
            List<Option> options = List.copyOf(q.options());
            String system = systemPrompt(q.memory().targetX(), q.memory().targetZ());
            String user = userPrompt(q);
            CompletableFuture<LlmTransport.Reply> call =
                    transport.send(LlmTransport.DECISION, system, user, schema(options.size()), MAX_TOKENS);
            CompletableFuture<Advice> out = new CompletableFuture<>();
            call.thenAccept(r -> out.complete(r.error().isEmpty() ? parse(r.content(), options) : Advice.failed(r.error())));
            out.whenComplete((a, e) -> {
                if (out.isCancelled()) call.cancel(false);
            });
            return out;
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(Advice.failed("error armando la consulta: " + e));
        }
    }

    /** Fijo mientras no cambie el destino (que va al final), para aprovechar la cache de prompt. */
    static String systemPrompt(int targetX, int targetZ) {
        StringBuilder sb = new StringBuilder("""
                Sos Clanky, un bot que juega Minecraft con mods. Las reglas no supieron resolver la situacion: decidis vos.
                Primero sobrevivir, despues llegar al destino.
                Caminar no gasta hambre; correr si. De noche hay que dormir o refugiarse.
                Acciones:
                """);
        for (Order.Type t : Order.Type.values()) {
            sb.append(t.name()).append(": ").append(t.help).append('\n');
        }
        sb.append("""
                Responde solo JSON: {"opcion":N,"plan":[{"accion":"...","x":0,"z":0,"arg":""}],"motivo":"corto"}
                opcion>=1 usa esa opcion de la lista (plan vacio). opcion=0 usa tu plan de 1 a 3 pasos.
                x,z: destino al viajar. En ESPERAR x=segundos. arg: id del animal (CAZAR) o del bloque (MINAR).
                No repitas lo que ya se probo.
                """);
        sb.append("Destino: x=").append(targetX).append(" z=").append(targetZ).append('.');
        return sb.toString();
    }

    static String userPrompt(Question q) {
        WorldState s = q.state();
        Memory m = q.memory();
        StringBuilder sb = new StringBuilder();
        sb.append("SITUACION ").append(q.situation()).append(": ").append(LlmText.clip(q.reason(), 180)).append('\n');
        sb.append("pos ").append(s.bx()).append(',').append(s.by()).append(',').append(s.bz())
                .append(", faltan ").append(Math.round(s.distTo(m.targetX(), m.targetZ()))).append('m');
        if (!s.overworld) sb.append(", otra dimension");
        if (!s.sky) sb.append(", bajo techo");
        sb.append("\nvida ").append(Math.round(s.hp)).append("/20, hambre ").append(s.food)
                .append("/20, comida ").append(s.foodItems);
        if (s.recentlyHurt) sb.append(", recibiendo daño");
        if (s.inLava) sb.append(", EN LAVA");
        if (s.lowAir) sb.append(", SIN AIRE");
        sb.append("\npico ").append(tier(s.pickTier)).append(", espada ").append(tier(s.swordTier))
                .append(", escudo ").append(s.shield ? "si" : "no").append(", armadura ").append(s.armor)
                .append(", bloques ").append(s.blocks).append(", troncos ").append(s.logs);
        if (s.bedItem) sb.append(", cama en inventario");
        sb.append("\nhora: ").append(LlmText.timeWords(s.timeOfDay));
        if (s.badWeather()) sb.append(s.thunder ? ", tormenta" : ", llueve");
        if (s.canSleep) sb.append(" (se puede dormir)");
        sb.append("\ncama cercana: ").append(place(s.bed, s));
        if (s.waterAhead != null) sb.append("; mucha agua adelante").append(s.canBoat ? " (tengo barco)" : "");
        if (s.rawFood > 0) sb.append("; comida cruda ").append(s.rawFood);
        if (s.chest != null) sb.append("; cofre seguro cerca");
        if (s.nearLog != null) sb.append("; troncos cerca");
        if (s.stoneNear) sb.append("; piedra cerca");

        sb.append("\nanimales: ");
        List<String> animals = new ArrayList<>();
        s.animals.stream().sorted(Comparator.comparingDouble(Animal::dist)).limit(4)
                .forEach(a -> animals.add(LlmText.clip(a.id(), 40) + " " + Math.round(a.dist()) + "m"));
        sb.append(animals.isEmpty() ? "ninguno" : String.join(", ", animals));

        sb.append("\nenemigos: ");
        List<String> threats = new ArrayList<>();
        s.threats.stream().sorted(Comparator.comparingDouble(Threat::dist)).limit(6)
                .forEach(t -> threats.add(LlmText.clip(t.name(), 24) + " " + Math.round(t.dist()) + "m"
                        + (t.seesMe() ? " (te ve)" : "")));
        sb.append(threats.isEmpty() ? "ninguno" : String.join(", ", threats));
        sb.append("\ntumba: ").append(place(m.saved.grave, s));

        if (!m.saved.dangers.isEmpty()) {
            List<String> zones = new ArrayList<>();
            m.saved.dangers.stream().sorted(Comparator.comparingDouble((Memory.Danger d) -> s.distTo(d.x, d.z))).limit(4)
                    .forEach(d -> zones.add(d.x + "," + d.z + " x" + d.deaths + " " + LlmText.clip(d.cause, 24)));
            sb.append("\nzonas donde mori: ").append(String.join("; ", zones));
        }

        sb.append("\nOPCIONES:");
        if (q.options().isEmpty()) sb.append(" ninguna");
        int n = 1;
        for (Option o : q.options()) {
            sb.append('\n').append(n++).append(") ").append(LlmText.clip(o.order().toString(), 60))
                    .append(" - ").append(LlmText.clip(o.note(), 70));
        }
        if (!q.tried().isEmpty()) {
            sb.append("\nYA PROBADO:");
            for (String t : q.tried().subList(Math.max(0, q.tried().size() - 6), q.tried().size())) {
                sb.append("\n- ").append(LlmText.clip(t, 90));
            }
        }
        return sb.toString();
    }

    private static String tier(int t) {
        return switch (t) {
            case -1 -> "no";
            case 0 -> "madera";
            case 1 -> "piedra";
            case 2 -> "hierro";
            default -> "diamante+";
        };
    }

    private static String place(Pos p, WorldState s) {
        return p == null ? "no" : p + " a " + Math.round(p.distXZ(s.x, s.z)) + "m";
    }

    static JsonObject schema(int options) {
        JsonObject plan = planSchema();
        JsonObject opcion = type("integer");
        opcion.addProperty("minimum", 0);
        opcion.addProperty("maximum", options);
        JsonObject motivo = type("string");
        motivo.addProperty("maxLength", 120);

        JsonObject root = object(Map.of());
        JsonObject props = root.getAsJsonObject("properties");
        props.add("opcion", opcion);
        props.add("plan", plan);
        props.add("motivo", motivo);
        root.add("required", strings("opcion", "plan", "motivo"));
        return root;
    }

    /** De 0 a 3 pasos hechos con las acciones que existen. */
    static JsonObject planSchema() {
        JsonArray actions = new JsonArray();
        for (Order.Type t : Order.Type.values()) actions.add(t.name());
        JsonObject action = type("string");
        action.add("enum", actions);

        JsonObject step = object(Map.of());
        JsonObject stepProps = step.getAsJsonObject("properties");
        stepProps.add("accion", action);
        stepProps.add("x", type("integer"));
        stepProps.add("z", type("integer"));
        JsonObject arg = type("string");
        arg.addProperty("maxLength", 64);
        stepProps.add("arg", arg);
        step.add("required", strings("accion", "x", "z", "arg"));

        JsonObject plan = type("array");
        plan.add("items", step);
        plan.addProperty("maxItems", MAX_STEPS);
        return plan;
    }

    static JsonObject type(String t) {
        JsonObject o = new JsonObject();
        o.addProperty("type", t);
        return o;
    }

    static JsonObject object(Map<String, JsonObject> properties) {
        JsonObject o = type("object");
        JsonObject props = new JsonObject();
        properties.forEach(props::add);
        o.add("properties", props);
        o.addProperty("additionalProperties", false);
        return o;
    }

    static JsonArray strings(String... values) {
        JsonArray a = new JsonArray();
        for (String v : values) a.add(v);
        return a;
    }

    /** Tolerante con el formato; si no se entiende, Advice.failed con el motivo. */
    static Advice parse(String content, List<Option> options) {
        try {
            JsonObject o = LlmText.jsonObject(content);
            if (o == null) return Advice.failed("la respuesta no es un JSON: " + LlmText.clip(content, 80));
            String why = LlmText.clip(string(get(o, "motivo")), 120);
            Integer chosen = integer(get(o, "opcion"));
            if (chosen != null && chosen >= 1 && chosen <= options.size()) {
                return new Advice(List.of(options.get(chosen - 1).order()), why, "");
            }
            JsonElement plan = get(o, "plan");
            List<Order> orders = new ArrayList<>();
            if (plan != null && plan.isJsonArray()) {
                for (JsonElement e : plan.getAsJsonArray()) {
                    if (orders.size() == MAX_STEPS) break;
                    orders.add(order(e));
                }
            }
            if (orders.isEmpty()) {
                return Advice.failed(chosen != null && chosen != 0
                        ? "la opcion " + chosen + " no existe" : "sin opcion ni plan");
            }
            return new Advice(List.copyOf(orders), why, "");
        } catch (RuntimeException e) {
            return Advice.failed(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    static Order order(JsonElement e) {
        if (!e.isJsonObject()) throw new IllegalArgumentException("un paso del plan no es un objeto");
        JsonObject step = e.getAsJsonObject();
        String name = plain(string(get(step, "accion"))).trim().replace(' ', '_').toUpperCase(Locale.ROOT);
        Order.Type type;
        try {
            type = Order.Type.valueOf(name);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("accion desconocida: '" + LlmText.clip(name, 30) + "'");
        }
        Integer x = integer(get(step, "x"));
        Integer z = integer(get(step, "z"));
        String arg = string(get(step, "arg")).trim().toLowerCase(Locale.ROOT);
        // Lo que la accion no usa se descarta: las ordenes se comparan enteras para no repetir fallos
        return switch (type) {
            case VIAJAR, VIAJAR_ROMPIENDO -> {
                if (x == null || z == null) throw new IllegalArgumentException(type + " sin x,z");
                boolean route = arg.equals(RoutePlanner.DIRECT) || arg.equals(RoutePlanner.LEFT) || arg.equals(RoutePlanner.RIGHT);
                yield new Order(type, x, z, route ? arg : "");
            }
            case ESPERAR -> Order.waitSeconds(x == null ? 30 : x);
            case CAZAR, MINAR, ACOMPANAR -> new Order(type, 0, 0, arg);
            default -> Order.of(type);
        };
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** Campo sin distinguir mayusculas ni acentos. */
    static JsonElement get(JsonObject o, String field) {
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (plain(e.getKey()).equalsIgnoreCase(field)) return e.getValue();
        }
        return null;
    }

    static String string(JsonElement e) {
        return e instanceof JsonPrimitive p ? p.getAsString() : "";
    }

    static Integer integer(JsonElement e) {
        if (!(e instanceof JsonPrimitive p)) return null;
        try {
            double d = Double.parseDouble(p.getAsString().trim());
            return Double.isFinite(d) ? (int) Math.round(d) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
