package com.localai.baritoneai.llm;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.localai.baritoneai.core.Advisor;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.ChatOrders;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * Traduce un pedido en palabras ("che, traete un poco de madera") a ordenes que el bot ya sabe hacer.
 * Solo se usa con jugadores autorizados, y lo que devuelve pasa igual por PlanValidator.
 */
public class OrderInterpreter {
    static final int MAX_TOKENS = 300;

    /** command o plan; los dos vacios = era charla. */
    public record Result(ChatOrders.Command command, List<Order> plan, String error) {
        static Result failed(String error) {
            return new Result(null, List.of(), error);
        }
    }

    private static final Map<String, ChatOrders.Kind> KINDS = Map.of(
            "ir", ChatOrders.Kind.IR, "venir", ChatOrders.Kind.VENIR, "seguirme", ChatOrders.Kind.ACOMPANAR,
            "campamento", ChatOrders.Kind.CAMPAMENTO, "parar", ChatOrders.Kind.PARAR,
            "continuar", ChatOrders.Kind.SEGUIR, "estado", ChatOrders.Kind.ESTADO);

    private final LlmTransport transport;

    public OrderInterpreter(LlmTransport transport) {
        this.transport = transport;
    }

    public CompletableFuture<Result> interpret(String player, String message, WorldState s, Memory m) {
        try {
            String user = LlmDecider.userPrompt(new Advisor.Question("ACTUAL", "un jugador te hablo", s, m, List.of(), List.of()))
                    + "\nMENSAJE DE " + LlmText.clip(player, 32) + ": " + LlmText.clip(message, 200);
            return transport.send(LlmTransport.DECISION, systemPrompt(), user, schema(), MAX_TOKENS)
                    .thenApply(r -> r.error().isEmpty() ? checkCoordinates(parse(r.content()), message) : Result.failed(r.error()));
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(Result.failed("error armando la consulta: " + e));
        }
    }

    /** Las coordenadas tienen que ser las que escribio el jugador: el modelo no las puede inventar. */
    static Result checkCoordinates(Result r, String message) {
        if (r.command() != null && r.command().kind() == ChatOrders.Kind.IR
                && !(says(message, r.command().x()) && says(message, r.command().z()))) {
            return Result.failed("coordenadas que el jugador no dijo");
        }
        for (Order o : r.plan()) {
            if (o.isTravel() && !(says(message, o.x()) && says(message, o.z()))) {
                return Result.failed("coordenadas que el jugador no dijo");
            }
        }
        return r;
    }

    private static boolean says(String message, int n) {
        return Pattern.compile("(?<![\\d-])" + Pattern.quote(String.valueOf(n)) + "(?!\\d)").matcher(message).find();
    }

    static String systemPrompt() {
        StringBuilder sb = new StringBuilder("""
                Sos el interprete de un bot de Minecraft. Traduci el mensaje del jugador a una orden.
                tipo:
                charla: no pide que hagas nada (saludo, pregunta, comentario)
                ir: ir a coordenadas que el jugador dijo (x,z). Nunca inventes coordenadas
                venir: ir hasta donde esta el jugador
                seguirme: seguir de cerca al jugador
                campamento: volver a viajar al campamento
                parar: quedarse quieto
                continuar: seguir con lo suyo
                estado: contar como esta
                tarea: hacer un plan de 1 a 3 pasos con estas acciones:
                """);
        for (Order.Type t : Order.Type.values()) {
            if (t != Order.Type.ACOMPANAR) sb.append(t.name()).append(": ").append(t.help).append('\n');
        }
        return sb.append("""
                En ESPERAR x=segundos. arg: id en ingles del animal (CAZAR) o del bloque (MINAR), ej. sheep, iron_ore.
                Si pide algo que no se puede hacer con esto, tipo=charla.
                Responde solo JSON: {"tipo":"...","x":0,"z":0,"plan":[{"accion":"...","x":0,"z":0,"arg":""}]}
                """).toString();
    }

    static JsonObject schema() {
        JsonObject tipo = LlmDecider.type("string");
        tipo.add("enum", LlmDecider.strings("charla", "ir", "venir", "seguirme", "campamento", "parar", "continuar", "estado", "tarea"));
        JsonObject root = LlmDecider.object(Map.of());
        JsonObject props = root.getAsJsonObject("properties");
        props.add("tipo", tipo);
        props.add("x", LlmDecider.type("integer"));
        props.add("z", LlmDecider.type("integer"));
        props.add("plan", LlmDecider.planSchema());
        root.add("required", LlmDecider.strings("tipo", "x", "z", "plan"));
        return root;
    }

    static Result parse(String content) {
        try {
            JsonObject o = LlmText.jsonObject(content);
            if (o == null) return Result.failed("la respuesta no es un JSON");
            String tipo = LlmDecider.string(LlmDecider.get(o, "tipo")).trim().toLowerCase(Locale.ROOT);
            if (tipo.equals("charla")) return new Result(null, List.of(), "");
            if (tipo.equals("tarea")) {
                List<Order> plan = new ArrayList<>();
                JsonElement steps = LlmDecider.get(o, "plan");
                if (steps != null && steps.isJsonArray()) {
                    for (JsonElement e : steps.getAsJsonArray()) if (plan.size() < 3) plan.add(LlmDecider.order(e));
                }
                return plan.isEmpty() ? Result.failed("tarea sin pasos") : new Result(null, List.copyOf(plan), "");
            }
            ChatOrders.Kind kind = KINDS.get(tipo);
            if (kind == null) return Result.failed("tipo desconocido: " + LlmText.clip(tipo, 30));
            if (kind != ChatOrders.Kind.IR) return new Result(new ChatOrders.Command(kind, 0, 0), List.of(), "");
            Integer x = LlmDecider.integer(LlmDecider.get(o, "x"));
            Integer z = LlmDecider.integer(LlmDecider.get(o, "z"));
            if (x == null || z == null || Math.abs((long) x) > 30_000_000L || Math.abs((long) z) > 30_000_000L) {
                return Result.failed("faltan las coordenadas");
            }
            return new Result(new ChatOrders.Command(kind, x, z), List.of(), "");
        } catch (RuntimeException e) {
            return Result.failed(String.valueOf(e.getMessage()));
        }
    }
}
