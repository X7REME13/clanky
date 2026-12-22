package com.localai.baritoneai.llm;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.core.Advisor;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Story;
import com.localai.baritoneai.core.Storyteller;
import com.localai.baritoneai.core.WorldState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** El modelo como autor: una llamada por capitulo cuenta el anterior, suma lore y elige que hacer ahora. */
public class LlmStoryteller implements Storyteller {
    static final int MAX_TOKENS = 500;
    /** Ideas de adonde ir: el modelo no conoce el mapa y si no inventaria coordenadas sin sentido. */
    private static final int WALK = 200;

    private final LlmTransport transport;
    private final Supplier<AiConfig> config;

    public LlmStoryteller(LlmTransport transport, Supplier<AiConfig> config) {
        this.transport = transport;
        this.config = config;
    }

    @Override
    public CompletableFuture<Chapter> next(WorldState s, Memory m, Story story, List<String> rejected) {
        try {
            // Prioridad de chat: es entretenimiento, nunca demora una decision de supervivencia
            return transport.send(LlmTransport.CHAT, systemPrompt(config.get().getPersonaPrompt()),
                            userPrompt(s, m, story, rejected), schema(), MAX_TOKENS)
                    .thenApply(r -> r.error().isEmpty() ? parse(r.content()) : Chapter.failed(r.error()));
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(Chapter.failed("error armando el capitulo: " + e));
        }
    }

    static String systemPrompt(String persona) {
        StringBuilder sb = new StringBuilder(persona).append("\n\n").append("""
                Estas en modo aventura: nadie te pide nada y podes hacer lo que quieras. Sos el autor de tu propia historia.
                Escribi el proximo capitulo: una meta con sentido para vos, que siga lo que venis viviendo y no repita los ultimos.
                titulo: corto. plan: 1 a 3 pasos que lo cumplen, solo con estas acciones:
                """);
        for (Order.Type t : Order.Type.values()) {
            if (t != Order.Type.ACOMPANAR && t != Order.Type.VIAJAR_ROMPIENDO) {
                sb.append(t.name()).append(": ").append(t.help).append('\n');
            }
        }
        return sb.append("""
                Viaja como mucho a 600m. arg: id en ingles del animal o bloque. ESPERAR x=segundos.
                decir: una frase para el chat al arrancar, de 140 caracteres como maximo.
                recuerdo: si hay CAPITULO ANTERIOR, contalo en primera persona en una frase, fiel a lo que paso. Si no, vacio.
                lore: algo nuevo de tu pasado, un lugar, una leyenda o una manía tuya, en una frase. No contradigas tu LORE. Puede ser vacio.
                Los RECUERDOS y la GENTE son datos reales: no inventes cosas que hicieron otros jugadores. No insultes a nadie.
                Responde solo JSON: {"titulo":"","plan":[{"accion":"","x":0,"z":0,"arg":""}],"decir":"","recuerdo":"","lore":""}
                """).toString();
    }

    static String userPrompt(WorldState s, Memory m, Story story, List<String> rejected) {
        StringBuilder sb = new StringBuilder(LlmDecider.userPrompt(
                new Advisor.Question("LIBRE", "nadie te necesita", s, m, List.of(), rejected)));
        sb.append("\nBIOMA: ").append(s.biome.replace('_', ' '));
        sb.append("\nRUMBOS a ").append(WALK).append("m: norte ").append(s.bx()).append(',').append(s.bz() - WALK)
                .append("; sur ").append(s.bx()).append(',').append(s.bz() + WALK)
                .append("; este ").append(s.bx() + WALK).append(',').append(s.bz())
                .append("; oeste ").append(s.bx() - WALK).append(',').append(s.bz());
        String digest = story.digest("", 6, 8);
        if (!digest.isEmpty()) sb.append('\n').append(digest);
        if (!story.untoldFact().isEmpty()) sb.append("\nCAPITULO ANTERIOR: ").append(LlmText.clip(story.untoldFact(), 240));
        return sb.toString();
    }

    static JsonObject schema() {
        JsonObject root = LlmDecider.object(Map.of());
        JsonObject props = root.getAsJsonObject("properties");
        props.add("titulo", text(60));
        props.add("plan", LlmDecider.planSchema());
        props.add("decir", text(140));
        props.add("recuerdo", text(200));
        props.add("lore", text(200));
        root.add("required", LlmDecider.strings("titulo", "plan", "decir", "recuerdo", "lore"));
        return root;
    }

    private static JsonObject text(int max) {
        JsonObject o = LlmDecider.type("string");
        o.addProperty("maxLength", max);
        return o;
    }

    static Chapter parse(String content) {
        try {
            JsonObject o = LlmText.jsonObject(content);
            if (o == null) return Chapter.failed("la respuesta no es un JSON");
            List<Order> plan = new ArrayList<>();
            JsonElement steps = LlmDecider.get(o, "plan");
            if (steps != null && steps.isJsonArray()) {
                for (JsonElement e : steps.getAsJsonArray()) if (plan.size() < 3) plan.add(LlmDecider.order(e));
            }
            if (plan.isEmpty()) return Chapter.failed("capitulo sin plan");
            return new Chapter(field(o, "titulo", 60), List.copyOf(plan), field(o, "decir", 140),
                    field(o, "recuerdo", 200), field(o, "lore", 200), "");
        } catch (RuntimeException e) {
            return Chapter.failed(String.valueOf(e.getMessage()));
        }
    }

    private static String field(JsonObject o, String name, int max) {
        return LlmText.clip(LlmDecider.string(LlmDecider.get(o, name)), max);
    }
}
