package com.localai.baritoneai.llm;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.core.Advisor;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Option;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.WorldState;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LlmTransportTest {
    private HttpServer server;
    private final AiConfig cfg = new AiConfig();
    private final List<JsonObject> requests = new CopyOnWriteArrayList<>();
    private final List<String> callLog = new CopyOnWriteArrayList<>();
    private final CountDownLatch firstArrived = new CountDownLatch(1);
    private volatile CountDownLatch gate = new CountDownLatch(0);
    private volatile int status = 200;
    private volatile boolean rejectSchema = false;
    private volatile String content = "{\"chat\":\"hola\"}";
    private volatile String finish = "stop";
    private LlmTransport transport;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            JsonObject req = JsonParser.parseString(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            requests.add(req);
            firstArrived.countDown();
            try {
                gate.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            boolean schema = req.getAsJsonObject("response_format").get("type").getAsString().equals("json_schema");
            int code = rejectSchema && schema ? 400 : status;
            String body = "{\"model\":\"m\",\"choices\":[{\"finish_reason\":\"" + finish + "\",\"message\":{\"content\":"
                    + new Gson().toJson(content) + "}}]}";
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(code, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        cfg.endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions";
        transport = new LlmTransport(() -> cfg, callLog::add, LlmTransport.CHAT_MAX_QUEUE_MS);
    }

    @AfterEach
    void stop() {
        gate.countDown();
        transport.close();
        server.stop(0);
    }

    private CompletableFuture<LlmTransport.Reply> send(int priority, String user) {
        return transport.send(priority, "sistema", user, LlmDecider.schema(0), 50);
    }

    private static <T> T get(CompletableFuture<T> f) throws Exception {
        return f.get(10, TimeUnit.SECONDS);
    }

    private static String userOf(JsonObject req) {
        return req.getAsJsonArray("messages").get(1).getAsJsonObject().get("content").getAsString();
    }

    @Test
    void sendsExpectedPayloadAndReadsContent() throws Exception {
        LlmTransport.Reply r = get(send(0, "u"));
        assertEquals("", r.error());
        assertEquals(content, r.content());
        JsonObject req = requests.get(0);
        assertEquals(cfg.model, req.get("model").getAsString());
        assertEquals(50, req.get("max_tokens").getAsInt());
        assertFalse(req.has("top_p"));
        assertFalse(req.has("top_k"));
        assertFalse(req.getAsJsonObject("chat_template_kwargs").get("enable_thinking").getAsBoolean());
        JsonObject format = req.getAsJsonObject("response_format").getAsJsonObject("json_schema");
        assertTrue(format.get("strict").getAsBoolean());
        assertEquals("respuesta", format.get("name").getAsString());
        assertTrue(callLog.get(0).startsWith("modelo=m"), callLog.get(0));
    }

    @Test
    void serverErrorComesBackAsReply() throws Exception {
        status = 500;
        assertEquals("HTTP 500", get(send(0, "u")).error());
    }

    @Test
    void cutAnswerIsExplained() throws Exception {
        content = "{\"chat\":\"ho";
        finish = "length";
        assertTrue(get(send(0, "u")).error().contains("maxTokens=50"));
    }

    @Test
    void fallsBackToJsonObjectAndRemembers() throws Exception {
        rejectSchema = true;
        assertEquals("", get(send(0, "a")).error());
        assertEquals("", get(send(0, "b")).error());
        assertEquals(3, requests.size());
        assertEquals("json_object", requests.get(2).getAsJsonObject("response_format").get("type").getAsString());
    }

    @Test
    void decisionsGoFirstAndCancelledRequestsNeverReachTheServer() throws Exception {
        gate = new CountDownLatch(1);
        CompletableFuture<LlmTransport.Reply> first = send(1, "primero");
        assertTrue(firstArrived.await(5, TimeUnit.SECONDS));
        CompletableFuture<LlmTransport.Reply> chat = send(1, "chat");
        CompletableFuture<LlmTransport.Reply> cancelled = send(0, "cancelado");
        CompletableFuture<LlmTransport.Reply> decision = send(0, "decision");
        cancelled.cancel(true);
        gate.countDown();
        get(first);
        get(decision);
        get(chat);
        assertEquals(List.of("primero", "decision", "chat"), requests.stream().map(LlmTransportTest::userOf).toList());
    }

    @Test
    void staleChatIsDropped() throws Exception {
        transport.close();
        transport = new LlmTransport(() -> cfg, callLog::add, 50);
        gate = new CountDownLatch(1);
        CompletableFuture<LlmTransport.Reply> first = send(0, "primero");
        assertTrue(firstArrived.await(5, TimeUnit.SECONDS));
        CompletableFuture<LlmTransport.Reply> chat = send(1, "viejo");
        Thread.sleep(120);
        gate.countDown();
        get(first);
        assertTrue(get(chat).error().contains("cola"));
        assertEquals(1, requests.size());
    }

    @Test
    void downServerAndBrokenConfigAreErrorsNotExceptions() throws Exception {
        server.stop(0);
        assertFalse(get(send(0, "u")).error().isEmpty());
        cfg.endpoint = "esto no es una url";
        assertFalse(get(send(0, "u")).error().isEmpty());
    }

    @Test
    void deciderSnapshotsStateOnCallerThreadAndCancelPropagates() throws Exception {
        gate = new CountDownLatch(1);
        content = "{\"opcion\":1,\"plan\":[],\"motivo\":\"ok\"}";
        LlmDecider decider = new LlmDecider(transport);
        WorldState s = new WorldState();
        Memory m = new Memory();
        List<Option> options = List.of(new Option(Order.of(Order.Type.REFUGIO), "seguro", 1));
        Advisor.Question q = new Advisor.Question("RUTA", "empate", s, m, options, List.of());

        CompletableFuture<Advisor.Advice> first = decider.ask(q);
        assertTrue(firstArrived.await(5, TimeUnit.SECONDS));
        CompletableFuture<Advisor.Advice> queued = decider.ask(q);
        s.food = 1;
        CompletableFuture<Advisor.Advice> last = decider.ask(q);
        queued.cancel(true);
        gate.countDown();

        assertEquals(List.of(Order.of(Order.Type.REFUGIO)), get(first).plan());
        assertEquals("", get(last).error());
        assertEquals(2, requests.size());
        assertTrue(userOf(requests.get(0)).contains("hambre 20/20"));
    }

    @Test
    void chatAnswersKeepsSixLinesAndStaysSilentOnErrors() throws Exception {
        ChatResponder chat = new ChatResponder(transport, () -> cfg);
        ChatResponder.Facts facts = new ChatResponder.Facts(1, 64, 2, 100, 20, "viajando", "", 13_000, "LORE: naci en un volcan");
        content = "{\"chat\":\"/#.  buenas\\nche\"}";
        for (int i = 0; i < 5; i++) assertEquals("buenas che", get(chat.reply("Ana", "hola " + i, facts)));
        String user = userOf(requests.get(4));
        assertTrue(user.contains("Ana: hola 4") && user.contains("hora: noche"), user);
        assertFalse(user.contains("hola 0"), user);
        assertEquals(6, user.substring(user.indexOf("RECIENTE:\n") + 10, user.indexOf("\nMENSAJE")).split("\n").length);
        status = 500;
        assertEquals("", get(chat.reply("Ana", "?", facts)));
    }

    @Test
    void chatNeverLeaksBrokenJson() {
        assertEquals("", ChatResponder.clean("{\"chat\": \"cortado"));
        assertEquals("", ChatResponder.clean("<think>mmm"));
        assertEquals("", ChatResponder.clean("{\"otra\":1}"));
        assertEquals("todo tranqui", ChatResponder.clean("todo tranqui"));
        assertEquals(140, ChatResponder.clean("{\"chat\":\"" + "a".repeat(300) + "\"}").length());
    }
}
