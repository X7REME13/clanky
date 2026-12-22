package com.localai.baritoneai.llm;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.ClankyLog;
import com.localai.baritoneai.DecisionLogger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Unica puerta a llama-server (un solo slot): un hilo, una cola con prioridad. Los futures nunca fallan:
 * los errores vuelven en Reply.error.
 */
public class LlmTransport implements AutoCloseable {
    public static final int DECISION = 0;
    public static final int CHAT = 1;
    static final long CHAT_MAX_QUEUE_MS = 20_000L;

    /** error vacio = respuesta usable. */
    public record Reply(String content, String error) {
        static Reply failed(String error) {
            return new Reply("", error);
        }
    }

    private record Job(int priority, long seq, long queuedMs, String system, String user, JsonObject schema,
                       int maxTokens, CompletableFuture<Reply> future) implements Comparable<Job> {
        @Override
        public int compareTo(Job o) {
            return priority != o.priority ? Integer.compare(priority, o.priority) : Long.compare(seq, o.seq);
        }
    }

    private static final Gson GSON = new Gson();

    private final Supplier<AiConfig> config;
    private final Consumer<String> callLog;
    private final long chatMaxQueueMs;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final PriorityBlockingQueue<Job> queue = new PriorityBlockingQueue<>();
    private final AtomicLong seq = new AtomicLong();
    private final Thread worker;
    /** Endpoint que rechazo json_schema; a ese se le pide json_object. Solo lo toca el hilo del transporte. */
    private String noSchemaEndpoint = "";

    public LlmTransport(Supplier<AiConfig> config) {
        this(config, line -> DecisionLogger.log("LLM", line), CHAT_MAX_QUEUE_MS);
    }

    LlmTransport(Supplier<AiConfig> config, Consumer<String> callLog, long chatMaxQueueMs) {
        this.config = config;
        this.callLog = callLog;
        this.chatMaxQueueMs = chatMaxQueueMs;
        worker = new Thread(this::loop, "clanky-llm");
        worker.setDaemon(true);
        worker.start();
    }

    public CompletableFuture<Reply> send(int priority, String system, String user, JsonObject jsonSchema, int maxTokens) {
        CompletableFuture<Reply> future = new CompletableFuture<>();
        queue.put(new Job(priority, seq.incrementAndGet(), System.currentTimeMillis(), system, user,
                jsonSchema, maxTokens, future));
        return future;
    }

    @Override
    public void close() {
        worker.interrupt();
    }

    private void loop() {
        while (!Thread.currentThread().isInterrupted()) {
            Job job;
            try {
                job = queue.take();
            } catch (InterruptedException e) {
                return;
            }
            if (job.future.isDone()) continue; // cancelado mientras esperaba
            Reply reply;
            try {
                if (job.priority >= CHAT && System.currentTimeMillis() - job.queuedMs > chatMaxQueueMs) {
                    reply = Reply.failed("descartado: espero demasiado en la cola");
                } else {
                    reply = call(job);
                }
            } catch (Throwable t) {
                reply = Reply.failed(t.getClass().getSimpleName() + ": "
                        + (t.getMessage() == null ? "timeout/conexion" : t.getMessage()));
                ClankyLog.warn("LLM", "Llamada fallida", t);
            }
            job.future.complete(reply);
        }
    }

    private Reply call(Job job) throws Exception {
        AiConfig cfg = config.get();
        boolean useSchema = job.schema != null && !cfg.endpoint.equals(noSchemaEndpoint);

        ClankyLog.info("LLM", "Pedido: sistema=" + job.system.length() + "c usuario=" + job.user.length()
                + "c maxTokens=" + job.maxTokens + " prioridad=" + job.priority);
        if (cfg.logFullPrompts) {
            ClankyLog.info("LLM_PROMPT", "SISTEMA:\n" + job.system);
            ClankyLog.info("LLM_PROMPT", "USUARIO:\n" + job.user);
        }

        long startMs = System.currentTimeMillis();
        HttpResponse<String> resp = post(cfg, job, useSchema);
        if (resp.statusCode() == 400 && useSchema) {
            ClankyLog.warn("LLM", "HTTP 400 con json_schema, reintento con json_object: " + LlmText.clip(resp.body(), 300));
            resp = post(cfg, job, false);
            if (resp.statusCode() != 400) noSchemaEndpoint = cfg.endpoint;
        }
        long elapsedMs = System.currentTimeMillis() - startMs;
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            ClankyLog.warn("LLM", "HTTP " + resp.statusCode() + " en " + elapsedMs + "ms: " + LlmText.clip(resp.body(), 300));
            return Reply.failed("HTTP " + resp.statusCode());
        }

        JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.isEmpty()) return Reply.failed("Sin choices en respuesta");
        JsonObject choice = choices.get(0).getAsJsonObject();
        JsonObject message = choice.getAsJsonObject("message");
        String content = stringOrEmpty(message, "content");
        String reasoning = stringOrEmpty(message, "reasoning_content");
        String finish = stringOrEmpty(choice, "finish_reason");

        callLog.accept(describeCall(root, finish, reasoning.length(), elapsedMs));
        ClankyLog.info("LLM", "Respuesta: " + LlmText.clip(content, 600));
        if (!reasoning.isEmpty()) {
            ClankyLog.info("LLM", "Razonamiento: " + LlmText.clip(reasoning, cfg.logFullPrompts ? 100_000 : 400));
        }
        if (cfg.logFullPrompts) ClankyLog.info("LLM_PROMPT", "RESPUESTA CRUDA:\n" + content);

        String error = "";
        if (content.isBlank()) {
            error = explainFailure("Respuesta vacia", finish, reasoning.length(), job.maxTokens, false);
        } else if ("length".equals(finish) && LlmText.jsonObject(content) == null) {
            error = explainFailure("Respuesta incompleta", finish, reasoning.length(), job.maxTokens, false);
        }
        return new Reply(content, error);
    }

    private HttpResponse<String> post(AiConfig cfg, Job job, boolean useSchema) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(cfg.endpoint))
                .timeout(Duration.ofSeconds(cfg.timeoutSeconds))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload(cfg, job, useSchema))))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static JsonObject payload(AiConfig cfg, Job job, boolean useSchema) {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", cfg.model);
        payload.addProperty("temperature", cfg.temperature);
        payload.addProperty("max_tokens", job.maxTokens);
        if (cfg.topP > 0.0) payload.addProperty("top_p", cfg.topP);
        if (cfg.topK > 0) payload.addProperty("top_k", cfg.topK);

        JsonObject kwargs = new JsonObject();
        kwargs.addProperty("enable_thinking", false);
        payload.add("chat_template_kwargs", kwargs);

        JsonObject format = new JsonObject();
        if (useSchema) {
            format.addProperty("type", "json_schema");
            JsonObject js = new JsonObject();
            js.addProperty("name", "respuesta");
            js.addProperty("strict", true);
            js.add("schema", job.schema);
            format.add("json_schema", js);
        } else {
            format.addProperty("type", "json_object");
        }
        payload.add("response_format", format);

        JsonArray messages = new JsonArray();
        messages.add(message("system", job.system));
        messages.add(message("user", job.user));
        payload.add("messages", messages);
        return payload;
    }

    private static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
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

    private static JsonObject objectAt(JsonObject obj, String field) {
        return obj != null && obj.has(field) && obj.get(field).isJsonObject() ? obj.getAsJsonObject(field) : null;
    }

    /** Modelo que realmente cargo el server, tokens (y cuantos de cache), tiempo y por que termino. */
    static String describeCall(JsonObject root, String finishReason, int reasoningChars, long elapsedMs) {
        String model = stringOrEmpty(root, "model");
        JsonObject usage = objectAt(root, "usage");
        JsonObject timings = objectAt(root, "timings");
        StringBuilder sb = new StringBuilder();
        sb.append("modelo=").append(model.isEmpty() ? "?" : model);
        sb.append(" prompt=").append(intAt(usage, "prompt_tokens"));
        int cached = intAt(timings, "cache_n");
        if (cached >= 0) sb.append(" (cache ").append(cached).append(")");
        sb.append(" resp=").append(intAt(usage, "completion_tokens"));
        if (reasoningChars > 0) sb.append(" razonamiento=").append(reasoningChars).append("c");
        double tps = (timings != null && timings.has("predicted_per_second") && !timings.get("predicted_per_second").isJsonNull())
                ? timings.get("predicted_per_second").getAsDouble() : -1;
        if (tps > 0) sb.append(" ").append(String.format(Locale.US, "%.1f", tps)).append("tok/s");
        sb.append(" ").append(String.format(Locale.US, "%.1f", elapsedMs / 1000.0)).append("s");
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
}
