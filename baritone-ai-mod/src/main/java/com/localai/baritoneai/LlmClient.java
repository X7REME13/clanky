package com.localai.baritoneai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class LlmClient {
    public static class BotDecision {
        public String subgoal = "";
        public String memoria = "";
        public String chat = "";
        public String baritone = "";
        public String action = "";
        public String emote = "none";
        public String error = "";
    }

    private static final Gson GSON = new Gson();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "baritone-ai-llm");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Deque<String> history = new ArrayDeque<>();
    private volatile String persistentPlan = "";

    private static String extractStringField(String raw, String field) {
        try {
            int s = raw.indexOf('{');
            int e = raw.lastIndexOf('}');
            if (s < 0 || e <= s) return "";
            JsonObject o = JsonParser.parseString(raw.substring(s, e + 1)).getAsJsonObject();
            return (o.has(field) && !o.get(field).isJsonNull()) ? o.get(field).getAsString().trim() : "";
        } catch (Exception ex) {
            return "";
        }
    }

    public boolean isBusy() {
        return busy.get();
    }

    public void clearHistory() {
        persistentPlan = "";
        synchronized (history) {
            history.clear();
        }
    }

    public void requestAsync(AiConfig config, String promptContext, String userGoal, Consumer<BotDecision> callback) {
        if (!busy.compareAndSet(false, true)) {
            BotDecision skipped = new BotDecision();
            skipped.error = "busy";
            callback.accept(skipped);
            return;
        }

        executor.submit(() -> {
            try {
                BotDecision decision = callSync(config, promptContext, userGoal);
                callback.accept(decision);
            } finally {
                busy.set(false);
            }
        });
    }

    private BotDecision callSync(AiConfig config, String promptContext, String userGoal) {
        BotDecision result = new BotDecision();
        try {
            JsonObject payload = new JsonObject();
            payload.addProperty("model", config.model);
            payload.addProperty("temperature", config.temperature);
            payload.addProperty("max_tokens", config.maxTokens);
            // top_p / top_k solo si estan configurados; si no, manda lo del script de llama-server
            if (config.topP > 0.0) payload.addProperty("top_p", config.topP);
            if (config.topK > 0) payload.addProperty("top_k", config.topK);

            JsonObject responseFormat = new JsonObject();
            responseFormat.addProperty("type", "json_object");
            payload.add("response_format", responseFormat);

            JsonObject chatKwargs = new JsonObject();
            chatKwargs.addProperty("enable_thinking", config.enableThinking);
            payload.add("chat_template_kwargs", chatKwargs);

            JsonArray messages = new JsonArray();

            JsonObject sysMsg = new JsonObject();
            sysMsg.addProperty("role", "system");
            sysMsg.addProperty("content", buildSystemPrompt(config));
            messages.add(sysMsg);

            StringBuilder userContent = new StringBuilder();
            synchronized (history) {
                if (!history.isEmpty()) {
                    userContent.append("HISTORIAL RECIENTE:\n");
                    for (String h : history) {
                        userContent.append("- ").append(h).append("\n");
                    }
                    userContent.append("\n");
                }
            }
            String curPlan = persistentPlan;
            if (!curPlan.isEmpty()) {
                userContent.append("TU PLAN MULTI-PASO ACTUAL (sigue el primer paso pendiente; solo reemplazalo en 'plan' si cambia la situacion): ")
                        .append(curPlan).append("\n\n");
            }
            userContent.append(promptContext).append("\n\nPETICION ACTUAL:\n").append(userGoal);

            JsonObject usrMsg = new JsonObject();
            usrMsg.addProperty("role", "user");
            usrMsg.addProperty("content", userContent.toString());
            messages.add(usrMsg);

            payload.add("messages", messages);

            String sysText = sysMsg.get("content").getAsString();
            String usrText = usrMsg.get("content").getAsString();
            ClankyLog.info("LLM", "Pedido: sistema=" + sysText.length() + "c usuario=" + usrText.length()
                    + "c historial=" + history.size() + " maxTokens=" + config.maxTokens
                    + " thinking=" + config.enableThinking + " | " + ClankyLog.clip(userGoal, 160));
            if (config.logFullPrompts) {
                ClankyLog.info("LLM_PROMPT", "SISTEMA:\n" + sysText);
                ClankyLog.info("LLM_PROMPT", "USUARIO:\n" + usrText);
            }

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(config.endpoint))
                    .timeout(Duration.ofSeconds(config.timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload)))
                    .build();

            long startMs = System.currentTimeMillis();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            long elapsedMs = System.currentTimeMillis() - startMs;
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                result.error = "HTTP " + resp.statusCode();
                ClankyLog.warn("LLM", "HTTP " + resp.statusCode() + " en " + elapsedMs + "ms: " + ClankyLog.clip(resp.body(), 300));
                return result;
            }

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                result.error = "Sin choices en respuesta";
                return result;
            }
            JsonObject choice = choices.get(0).getAsJsonObject();
            JsonObject message = choice.getAsJsonObject("message");
            String rawContent = stringOrEmpty(message, "content");
            String reasoning = stringOrEmpty(message, "reasoning_content");
            String finishReason = stringOrEmpty(choice, "finish_reason");

            // Una linea por llamada: modelo real, tokens, tiempo y por que termino.
            DecisionLogger.log("LLM", describeCall(root, finishReason, reasoning.length(), elapsedMs));

            ClankyLog.info("LLM", "Respuesta: " + ClankyLog.clip(rawContent, 600));
            if (!reasoning.isEmpty()) {
                ClankyLog.info("LLM", "Razonamiento: " + ClankyLog.clip(reasoning, config.logFullPrompts ? 100000 : 400));
            }
            if (config.logFullPrompts) {
                ClankyLog.info("LLM_PROMPT", "RESPUESTA CRUDA:\n" + rawContent);
            }

            BotDecision parsed = parseDecisionJson(rawContent);
            if (!parsed.error.isEmpty()) {
                parsed.error = explainFailure(parsed.error, finishReason, reasoning.length(),
                        config.maxTokens, config.enableThinking);
                return parsed;
            }
            parsed.memoria = extractStringField(rawContent, "memoria");
            String newPlan = extractStringField(rawContent, "plan");
            if (!newPlan.isEmpty() && !newPlan.equals(persistentPlan)) {
                persistentPlan = shortenNoEllipsis(newPlan, 200);
                DecisionLogger.log("PLAN", persistentPlan);
            }
            String thought = extractStringField(rawContent, "pensamiento");
            if (!thought.isEmpty()) {
                DecisionLogger.log("PENSAMIENTO", shortenNoEllipsis(thought, 200));
            }
            synchronized (history) {
                String chatTag = parsed.chat.isEmpty() ? "(silencio)" : "(ya comentaste en chat; no repitas esa frase)";
                history.addLast("Plan=\"" + shortenNoEllipsis(parsed.subgoal, 55)
                        + "\" | baritone=\"" + parsed.baritone
                        + "\" | action=\"" + parsed.action
                        + "\" | " + chatTag);
                while (history.size() > 8) {
                    history.removeFirst();
                }
            }
            return parsed;
        } catch (Exception e) {
            result.error = e.getClass().getSimpleName() + ": " + (e.getMessage() == null ? "timeout/conexion" : e.getMessage());
            ClankyLog.warn("LLM", "Llamada fallida a " + config.endpoint, e);
            return result;
        }
    }

    public static String buildSystemPrompt(AiConfig config) {
        StringBuilder goals = new StringBuilder();
        goals.append("JERARQUIA DE OBJETIVOS:\n");
        goals.append("- OBJETIVO GENERAL (MAIN GOAL): ").append(config.mainGoal).append("\n");
        if (config.shortTermGoal != null && !config.shortTermGoal.isBlank()) {
            goals.append("- OBJETIVO A CORTO PLAZO: ").append(config.shortTermGoal).append("\n");
        }
        if (config.mediumTermGoal != null && !config.mediumTermGoal.isBlank()) {
            goals.append("- OBJETIVO A MEDIANO PLAZO: ").append(config.mediumTermGoal).append("\n");
        }
        if (config.longTermPlan != null && !config.longTermPlan.isBlank()) {
            goals.append("- PLAN A LARGO PLAZO (BRUJULA FIJA — NO PIERDAS EL FOCO): ").append(config.longTermPlan).append("\n");
        }
        goals.append("LIBERTAD DE INTERPRETACION: Tu meta suprema es SOBREVIVIR (no morir) y experimentar el juego con curiosidad y criterio propio. ")
                .append("Usa los objetivos a corto y mediano plazo como guia flexible, interpretando el entorno, el inventario y los mods sin actuar como robot.\n");

        String homeRule = config.hasHome
                ? "- HOGAR PROPIO (" + config.homeX + ", " + config.homeY + ", " + config.homeZ + "): Respeta tu zona (" + config.maxHomeRadius + "m) salvo que salgas a explorar conscientemente. Si es de noche con hostiles y tu hogar NO esta marcado como peligroso, puedes volver con goto.\n"
                : "- SIN CASA TODAVIA: Todavia NO tenes casa ni base fija. PROHIBIDO decir 'vuelvo a casa' o intentar volver al spawn. Cuando juntes ~71 bloques (tablones/piedra) y quieras levantar tu refugio 5x4x5 en un claro plano libre, el constructor automatico lo hara o podes pedir action: \"buildhouse\".\n";

        return config.getPersonaPrompt() + "\n\n"
                + "IDENTIDAD FIJA: En el juego sos Clanky; habla siempre en primera persona (yo/mi), nunca en tercera persona.\n\n"
                + goals + "\n"
                + ModKnowledge.getModpackSummary() + "\n\n"
                + "REGLAS DE CONTROL (OBLIGATORIO RESPONDER UNICAMENTE UN JSON VALIDO):\n"
                + "{\"pensamiento\": \"1 frase (<=25 palabras): que ves y que conviene hacer ahora\", "
                + "\"plan\": \"plan de 3 pasos cortos '1) .. 2) .. 3) ..' (<=150 chars); dejalo vacio para mantener el plan actual\", "
                + "\"subgoal\": \"plan corto actual <=60 chars\", "
                + "\"memoria\": \"leccion o dato corto nuevo para recordar entre sesiones o vacio\", "
                + "\"chat\": \"mensaje corto en español <=140 chars o vacio\", "
                + "\"baritone\": \"comando baritone SIN # ni / o vacio\", "
                + "\"action\": \"accion directa de mundo/mods o vacio\", "
                + "\"emote\": \"none|dance|spin|wave|panic|jump\"}\n\n"
                + "Elige UN SOLO comando por turno: o en \"baritone\" (dejando \"action\": \"\"), o en \"action\" (dejando \"baritone\": \"\").\n"
                + "Comandos \"baritone\" validos (acepta IDs vanilla Y de mods vistos en tu telemetria):\n"
                + "- mine [cantidad] <bloque> (ej: mine 6 oak_log, mine 8 techreborn:rubber_log, mine 10 stone, mine 6 create:zinc_ore, mine 4 farmersdelight:wild_cabbages, mine 4 botania:white_mystical_flower) — el numero SIEMPRE va ANTES del bloque\n"
                + "- pickup (SIN numeros; opcionalmente pickup <id_item> para recoger drops del suelo)\n"
                + "- follow player <nombre> (si un jugador te pide seguirlo o acompañarlo)\n"
                + "- goto <x> <y> <z> (separados por espacios, SIN comas; ir a un punto seguro concreto)\n"
                + "- explore | farm | tunnel | surface | come | stop\n"
                + "Comandos \"action\" validos (interaccion directa con el mundo y mods):\n"
                + "- interact <x> <y> <z> o interact <id_bloque> (acercarse y hacer click derecho en Waystones, tablones Bountiful, sweet_berry_bush, bloques de Farmer's Delight/Create/Botania/Casino/Spectrum/Supplementaries/Chipped/RPG, campanas, etc.)\n"
                + "- inspect <entidad> (acercarse e interactuar con aldeanos, comerciantes, chocobos o fauna de mods cercana; ej: inspect villager, inspect chococraft:chocobo)\n"
                + "- use_item <item> (usar un item de tu inventario como brujulas de mods, libros guia o pociones)\n"
                + "- hunt <animal> (cazar un animal pasivo cercano como pig/cow/sheep/chicken/duck/deer si necesitas comida)\n"
                + "- sleep (dormir en una cama cercana de noche)\n"
                + "- recover_grave (ir a recuperar tu propia tumba YIGD si moriste y es seguro volver)\n"
                + "- store_chest (guardar items sobrantes en el cofre de tu propia casa)\n"
                + "- buildhouse (iniciar construccion de tu casa 5x4x5 si tenes bloques suficientes y no tenes hogar)\n\n"
                + "Reglas de convivencia y supervivencia:\n"
                + "- HERRAMIENTAS: El mod craftea automaticamente tablones, palos, mesa, pico, espada y hacha apenas juntas troncos (*_log) y piedra/hierro, y equipa armaduras automaticamente. NUNCA mines piedra ni menas sin pico adecuado.\n"
                + homeRule
                + "- En ciclos autonomos (sin que nadie te hable), deja \"chat\": \"\" la mayoria de las veces salvo que ocurra algo interesante, descubras un mod/estructura o tengas un vecino cerca (y solo si el chat publico esta permitido).\n"
                + "- Nunca pongas / ni # al inicio de \"baritone\", \"action\" ni \"chat\". Mantente en <=140 chars en \"chat\".\n"
                + "- TONO NATURAL: Habla siempre como un jugador real relajado en multiplayer, sin exageraciones ni signos de exclamacion repetidos.\n"
                + "- Usa \"emote\": \"none\" por defecto; wave/panic/jump solo cuando tenga sentido fisico real.";
    }

    public static BotDecision parseDecisionJson(String raw) {
        BotDecision out = new BotDecision();
        if (raw == null || raw.isBlank()) {
            out.error = "Respuesta vacia";
            return out;
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("```")) {
            int firstNl = cleaned.indexOf('\n');
            if (firstNl >= 0) cleaned = cleaned.substring(firstNl + 1);
            int lastFence = cleaned.lastIndexOf("```");
            if (lastFence >= 0) cleaned = cleaned.substring(0, lastFence);
            cleaned = cleaned.trim();
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start >= 0 && end > start) {
            cleaned = cleaned.substring(start, end + 1);
        }
        try {
            JsonObject obj = JsonParser.parseString(cleaned).getAsJsonObject();
            if (obj.has("subgoal") && !obj.get("subgoal").isJsonNull()) {
                out.subgoal = obj.get("subgoal").getAsString().trim();
            }
            if (obj.has("chat") && !obj.get("chat").isJsonNull()) {
                out.chat = obj.get("chat").getAsString().trim();
            }
            if (obj.has("baritone") && !obj.get("baritone").isJsonNull()) {
                out.baritone = obj.get("baritone").getAsString().trim();
            }
            if (obj.has("action") && !obj.get("action").isJsonNull()) {
                String act = obj.get("action").getAsString().trim();
                if (!act.equalsIgnoreCase("none") && !act.equalsIgnoreCase("null")) {
                    out.action = act;
                }
            }
            if (obj.has("emote") && !obj.get("emote").isJsonNull()) {
                out.emote = obj.get("emote").getAsString().trim();
            }
        } catch (Exception e) {
            out.baritone = "";
            out.action = "";
            out.emote = "none";
            if (looksLikeBrokenJson(raw)) {
                // JSON cortado o mal formado: nunca mandarlo al chat publico
                out.chat = "";
                out.error = "JSON invalido o cortado: " + shorten(raw.replaceAll("[\\r\\n]+", " "), 80);
            } else {
                // Texto plano (el modelo respondio sin JSON): se usa como chat, como antes
                out.chat = shorten(raw.replaceAll("[\\r\\n]+", " "), 140);
            }
        }
        return out;
    }

    static String stringOrEmpty(JsonObject obj, String field) {
        if (obj == null || !obj.has(field) || obj.get(field).isJsonNull()) return "";
        try {
            return obj.get(field).getAsString();
        } catch (Exception e) {
            return "";
        }
    }

    private static int intAt(JsonObject obj, String field) {
        if (obj == null || !obj.has(field) || obj.get(field).isJsonNull()) return -1;
        try {
            return (int) Math.round(obj.get(field).getAsDouble());
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Resumen de una llamada para el log: modelo que realmente cargo llama-server (no el de la config),
     * tokens del prompt (y cuantos salieron de cache), tokens generados, razonamiento, tiempo y finish_reason.
     */
    static String describeCall(JsonObject root, String finishReason, int reasoningChars, long elapsedMs) {
        String model = stringOrEmpty(root, "model");
        JsonObject usage = (root != null && root.has("usage") && root.get("usage").isJsonObject())
                ? root.getAsJsonObject("usage") : null;
        JsonObject timings = (root != null && root.has("timings") && root.get("timings").isJsonObject())
                ? root.getAsJsonObject("timings") : null;
        StringBuilder sb = new StringBuilder();
        sb.append("modelo=").append(model.isEmpty() ? "?" : model);
        sb.append(" prompt=").append(intAt(usage, "prompt_tokens"));
        int cached = intAt(timings, "cache_n");
        if (cached >= 0) sb.append(" (cache ").append(cached).append(")");
        sb.append(" resp=").append(intAt(usage, "completion_tokens"));
        if (reasoningChars > 0) sb.append(" razonamiento=").append(reasoningChars).append("c");
        double tps = (timings != null && timings.has("predicted_per_second") && !timings.get("predicted_per_second").isJsonNull())
                ? timings.get("predicted_per_second").getAsDouble() : -1;
        if (tps > 0) sb.append(" ").append(String.format(java.util.Locale.US, "%.1f", tps)).append("tok/s");
        sb.append(" ").append(String.format(java.util.Locale.US, "%.1f", elapsedMs / 1000.0)).append("s");
        sb.append(" fin=").append(finishReason.isEmpty() ? "?" : finishReason);
        return sb.toString();
    }

    /** Agrega al error la causa probable cuando el modelo no llego a escribir el JSON. */
    static String explainFailure(String error, String finishReason, int reasoningChars, int maxTokens, boolean thinking) {
        if (!"length".equals(finishReason)) return error;
        if (reasoningChars > 0) {
            return error + " (gasto los maxTokens=" + maxTokens + " pensando y no llego a responder; "
                    + (thinking ? "apagar enableThinking o subir maxTokens)" : "bajar --reasoning-budget del script)");
        }
        return error + " (respuesta cortada por maxTokens=" + maxTokens + "; conviene subirlo)";
    }

    /** Texto que intento ser JSON (llaves, comillas de clave o restos de razonamiento) y no debe salir al chat. */
    static boolean looksLikeBrokenJson(String raw) {
        if (raw == null) return false;
        String s = raw.trim();
        return s.contains("{") || s.contains("}") || s.contains("\":")
                || s.startsWith("```") || s.toLowerCase(java.util.Locale.ROOT).contains("<think>");
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max - 3) + "...";
    }

    private static String shortenNoEllipsis(String s, int max) {
        if (s == null) return "";
        String clean = s.replaceAll("[\\r\\n]+", " ").trim();
        if (clean.length() <= max) return clean;
        return clean.substring(0, max).trim();
    }
}
