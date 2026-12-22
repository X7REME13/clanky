package com.localai.baritoneai.game;

import com.localai.baritoneai.DecisionLogger;
import com.localai.baritoneai.core.Agent;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Narrator;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.RequestDesk;
import com.localai.baritoneai.core.SkillResult;
import com.localai.baritoneai.core.Story;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.llm.OrderInterpreter;
import net.minecraft.client.MinecraftClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Lo que piden los jugadores: de a uno, en orden, y avisando a cada quien. Todo en el hilo del juego. */
public final class PlayerRequests {
    /** Con gente esperando, un solo pedido no puede acaparar al bot mas que esto. */
    private static final long MAX_WITH_QUEUE_MS = 45L * 60_000L;

    /** command, o plan si lo tradujo el modelo. */
    private record Job(ChatOrders.Command command, List<Order> plan) {}

    private final MinecraftClient client;
    private final Agent agent;
    private final Memory memory;
    private final ChatSender sender;
    private final OrderInterpreter interpreter;
    private final Story story;
    private final Supplier<WorldState> last;
    private final Supplier<String> status;
    private final Supplier<Long> pauseMs;
    private final BiConsumer<String, String> talk;

    private final RequestDesk<Job> desk = new RequestDesk<>();
    private final Map<String, CompletableFuture<?>> interpreting = new HashMap<>();
    /** Ordenes del pedido activo que faltan terminar. */
    private final List<Order> pending = new ArrayList<>();
    private boolean trip;
    /** Mensaje para cerrar el pedido activo en el proximo tick, o null. */
    private String closing;
    private long startedMs;
    private long lastRequestMs = System.currentTimeMillis();
    private long lastRefusalMs;

    public PlayerRequests(MinecraftClient client, Agent agent, Memory memory, ChatSender sender, OrderInterpreter interpreter,
                          Story story, Supplier<WorldState> last, Supplier<String> status, Supplier<Long> pauseMs,
                          BiConsumer<String, String> talk) {
        this.client = client;
        this.agent = agent;
        this.memory = memory;
        this.sender = sender;
        this.interpreter = interpreter;
        this.story = story;
        this.last = last;
        this.status = status;
        this.pauseMs = pauseMs;
        this.talk = talk;
    }

    public void reset() {
        interpreting.values().forEach(f -> f.cancel(true));
        interpreting.clear();
        desk.clear();
        pending.clear();
        trip = false;
        closing = null;
        touch();
    }

    /** Alguien lo necesito recien: corre de nuevo el plazo del modo aventura. */
    public void touch() {
        lastRequestMs = System.currentTimeMillis();
    }

    public long lastRequestMs() {
        return lastRequestMs;
    }

    public boolean isBusy() {
        return desk.active() != null;
    }

    /** Es parte de un pedido: el resultado se le avisa a quien lo pidio, no hace falta narrarlo. */
    public boolean owns(Order o) {
        return pending.contains(o);
    }

    private void say(String text) {
        sender.answer(text);
    }

    // ---- Llegada de pedidos ----

    public void onOrder(ChatOrders.Command cmd, String player) {
        DecisionLogger.log("ORDEN_CHAT", player + ": " + cmd);
        cancelInterpretation(player);
        if (last.get() == null) {
            say("recien entro, " + player + ", dame un segundo");
            return;
        }
        if (cmd.kind() == ChatOrders.Kind.ESTADO) {
            String busy = desk.active() == null ? "" : ". estoy con el pedido de " + desk.active().player();
            say(status.get() + busy);
            return;
        }
        submit(player, new Job(cmd, List.of()));
    }

    /** Pedido en palabras: el modelo lo traduce a ordenes, o se contesta si era charla. */
    public void onRequest(String player, String message) {
        if (last.get() == null) return;
        cancelInterpretation(player);
        CompletableFuture<OrderInterpreter.Result> asked = interpreter.interpret(player, message, last.get(), memory);
        interpreting.put(player, asked);
        asked.thenAccept(r -> client.execute(() -> {
            if (!interpreting.remove(player, asked) || last.get() == null) return; // hablo de nuevo, o se desconecto
            if (!r.error().isEmpty()) {
                DecisionLogger.log("ORDEN_CHAT", player + ": no la entendi (" + r.error() + ")");
                say("no te entendi, " + player + ", proba con algo como: ve a 100 200, tala, seguime o para");
            } else if (r.command() != null) {
                onOrder(r.command(), player);
            } else if (!r.plan().isEmpty()) {
                DecisionLogger.log("ORDEN_CHAT", player + ": " + r.plan());
                submit(player, new Job(null, r.plan()));
            } else {
                talk.accept(player, message);
            }
        }));
    }

    private void cancelInterpretation(String player) {
        CompletableFuture<?> f = interpreting.remove(player);
        if (f != null) f.cancel(true);
    }

    public void onRefused(String player) {
        long now = System.currentTimeMillis();
        if (now - lastRefusalMs < 60_000L) return;
        lastRefusalMs = now;
        say("a vos no te puedo hacer caso, " + player + ", no estas en mi lista");
    }

    private void submit(String player, Job job) {
        touch();
        story.asked(player);
        RequestDesk.Entry<Job> current = desk.active();
        switch (desk.submit(player, job)) {
            case START -> start();
            case QUEUED -> say("estoy ocupado con lo que me pidio " + current.player() + ", " + player
                    + ". cuando termine hago lo tuyo" + (desk.waitingCount() > 1 ? " (hay " + (desk.waitingCount() - 1) + " antes)" : ""));
            case UPDATED -> say("anotado el cambio, " + player + ". sigo ocupado con lo de " + current.player() + ", despues voy con lo tuyo");
            case FULL -> say("tengo demasiados pedidos, " + player + ", decimelo de nuevo en un rato");
        }
    }

    // ---- Trabajo ----

    private void start() {
        Job job = desk.active().job();
        String player = desk.active().player();
        startedMs = System.currentTimeMillis();
        pending.clear();
        trip = false;
        closing = null;
        if (job.command() == null) {
            String doing = Narrator.doing(job.plan().get(0));
            run(job.plan(), doing.isEmpty() ? "dale" : "dale, " + doing);
            return;
        }
        ChatOrders.Command cmd = job.command();
        switch (cmd.kind()) {
            case VENIR -> {
                Pos at = whereIs(player);
                if (at == null) end("no te veo, " + player + ", pasame las coordenadas");
                else run(List.of(Order.travel(at.x(), at.z(), "")), "dale, voy para ahi");
            }
            case ACOMPANAR -> run(List.of(new Order(Order.Type.ACOMPANAR, 0, 0, player.toLowerCase(Locale.ROOT))), "dale, te sigo");
            case TAREA -> run(List.of(Order.of(cmd.task())), "dale, " + Narrator.doing(Order.of(cmd.task())));
            case TUMBA -> run(List.of(Order.of(Order.Type.TUMBA)), "dale, voy por mis cosas");
            case IR -> travel(cmd.x(), cmd.z(), "dale, voy a " + cmd.x() + " " + cmd.z());
            case CAMPAMENTO -> travel(memory.configTargetX, memory.configTargetZ, "dale, voy para el campamento");
            case PARAR -> {
                long ms = pauseMs.get();
                if (ms > 0) agent.pauseFor(System.currentTimeMillis(), ms);
                else agent.setPaused(true);
                end("listo, me quedo aca");
            }
            case SEGUIR -> {
                agent.setPaused(false);
                end("dale, sigo con lo mio");
            }
            default -> end("");
        }
    }

    private void travel(int x, int z, String answer) {
        trip = true;
        agent.setTarget(x, z);
        say(answer);
    }

    private void run(List<Order> orders, String answer) {
        String no = agent.command(orders, last.get());
        if (no != null) {
            end("no puedo: " + no);
            return;
        }
        pending.addAll(orders);
        say(answer);
    }

    private Pos whereIs(String player) {
        if (client.world == null) return null;
        return client.world.getPlayers().stream()
                .filter(p -> p.getGameProfile().getName().equalsIgnoreCase(player)).findFirst()
                .map(p -> new Pos(p.getBlockX(), p.getBlockY(), p.getBlockZ())).orElse(null);
    }

    /** Cierra el pedido activo y arranca el que sigue. */
    private void end(String message) {
        if (!message.isBlank()) say(message);
        pending.clear();
        trip = false;
        touch();
        RequestDesk.Entry<Job> next = desk.finish();
        if (next == null) return;
        say(next.player() + ", ahora si, voy con lo tuyo");
        start();
    }

    // ---- Avisos del agente ----

    /** true si la orden era de un pedido. */
    public boolean onFinish(Order o, SkillResult r) {
        if (!pending.remove(o)) return false;
        String player = desk.active() == null ? "" : desk.active().player();
        if (r.isOk() && !pending.isEmpty()) return true;
        WorldState s = last.get();
        if (r.isOk() && s != null) story.remember(Story.when(s.day, s.timeOfDay), "ayude a " + player + ": " + Narrator.doing(o));
        // Todavia corre dentro del tick del agente: lo proximo arranca en el tick siguiente
        closing = player + ", " + Narrator.report(o, r);
        return true;
    }

    /** true si llegar era lo que le habian pedido. */
    public boolean onArrival() {
        if (!trip || desk.active() == null) return false;
        closing = desk.active().player() + ", listo, llegue";
        return true;
    }

    /** Murio: un viaje sigue solo, una tarea se pierde. */
    public void onDeath() {
        if (desk.active() != null && !trip) closing = desk.active().player() + ", me mori y no pude terminar lo que me pediste";
        pending.clear();
    }

    /** En cada tick vivo, despues del agente. */
    public void tick(long now) {
        if (closing == null && desk.waitingCount() > 0 && desk.active() != null && now - startedMs > MAX_WITH_QUEUE_MS) {
            closing = desk.active().player() + ", ya le dedique mucho a lo tuyo y hay gente esperando, lo dejo aca";
        }
        if (closing == null) return;
        String message = closing;
        closing = null;
        if (desk.active() == null) say(message);
        else end(message);
    }
}
