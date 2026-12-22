package com.localai.baritoneai.game;

import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.ClankyLog;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.function.Supplier;

/** Envio de mensajes al chat del servidor, con cooldown y anti-repeticion. */
public final class ChatSender {
    private static final int MAX_LEN = 160;
    private static final long DEDUPE_WINDOW_MS = 300000L;
    private static final long ECHO_WINDOW_MS = 10000L;
    private static final int MAX_PUBLIC_HISTORY = 10;

    private record SentEntry(String text, long timeMs) {}

    private final Supplier<AiConfig> config;
    private final Deque<SentEntry> sentRecently = new ArrayDeque<>();
    private final Deque<SentEntry> recentPublicChats = new ArrayDeque<>();
    /** Una respuesta a un jugador no se pierde porque el bot venia contando algo. */
    private static final long COMMENT_GAP_MS = 6000L;
    private long lastChatSentMs = 0L;
    private long lastReplyMs = 0L;

    public ChatSender(Supplier<AiConfig> config) {
        this.config = config;
    }

    /** Respuesta o mensaje pedido: respeta el cooldown entre respuestas y no repite lo de los ultimos 5 min. */
    public synchronized void send(MinecraftClient c, String raw) {
        send(c, raw, false);
    }

    /** Comentario propio: cede el lugar si se hablo recien. */
    public synchronized void comment(MinecraftClient c, String raw) {
        send(c, raw, true);
    }

    private void send(MinecraftClient c, String raw, boolean own) {
        String clean = clean(raw);
        if (clean.isEmpty()) return;
        if (clean.length() > MAX_LEN) {
            clean = clean.substring(0, MAX_LEN - 3) + "...";
        }

        AiConfig cfg = config.get();
        if (!cfg.sendToServerChat) {
            localFeedback("§d[BaritoneAI (silencio)] §f" + clean);
            return;
        }

        long now = System.currentTimeMillis();
        if (isDuplicateRecentPublicChat(clean, now)) {
            localFeedback("§7[BaritoneAI dedup] §f" + clean);
            return;
        }
        long wait = own ? COMMENT_GAP_MS - (now - lastChatSentMs) : cfg.chatCooldownSeconds * 1000L - (now - lastReplyMs);
        if (wait > 0) {
            localFeedback("§7[BaritoneAI cooldown] §f" + clean);
            return;
        }
        if (c.getNetworkHandler() != null) {
            lastChatSentMs = now;
            if (!own) lastReplyMs = now;
            synchronized (sentRecently) {
                sentRecently.addLast(new SentEntry(clean, now));
            }
            synchronized (recentPublicChats) {
                recentPublicChats.addLast(new SentEntry(clean.toLowerCase(Locale.ROOT), now));
                while (recentPublicChats.size() > MAX_PUBLIC_HISTORY) {
                    recentPublicChats.removeFirst();
                }
            }
            ClankyLog.out("[BaritoneAI] Chat saliente -> " + clean);
            c.getNetworkHandler().sendChatMessage(clean);
        }
    }

    /** Saludo de ingreso: sin cooldown ni anti-repeticion (cada ingreso tiene su saludo). */
    public synchronized void sendGreeting(MinecraftClient c, String text) {
        String clean = clean(text);
        if (clean.isEmpty()) return;
        if (!config.get().sendToServerChat) {
            localFeedback("§d[BaritoneAI (silencio)] §f" + clean);
            return;
        }
        if (c.getNetworkHandler() == null) return;
        long now = System.currentTimeMillis();
        lastChatSentMs = now;
        synchronized (sentRecently) {
            sentRecently.addLast(new SentEntry(clean, now));
        }
        ClankyLog.out("[BaritoneAI] Chat saliente -> " + clean);
        c.getNetworkHandler().sendChatMessage(clean);
    }

    private static final long ANSWER_GAP_MS = 1500L;
    private static final int MAX_OUTBOX = 8;
    private final Deque<String> outbox = new ArrayDeque<>();

    /** Respuesta a un pedido: no se pierde por cooldown ni por repetida; sale en orden, de a una. */
    public synchronized void answer(String raw) {
        String clean = clean(raw);
        if (clean.isEmpty()) return;
        outbox.addLast(clean.length() > MAX_LEN ? clean.substring(0, MAX_LEN - 3) + "..." : clean);
        while (outbox.size() > MAX_OUTBOX) outbox.removeFirst();
    }

    /** En cada tick: manda la proxima respuesta en espera. */
    public synchronized void tick(MinecraftClient c) {
        if (outbox.isEmpty() || System.currentTimeMillis() - lastChatSentMs < ANSWER_GAP_MS) return;
        lastReplyMs = System.currentTimeMillis();
        sendGreeting(c, outbox.removeFirst());
    }

    /** True si el mensaje parece eco de algo que mandamos nosotros, o viene con nuestro nombre como remitente. */
    public synchronized boolean isSelfEcho(String msg, String myName) {
        long now = System.currentTimeMillis();
        synchronized (sentRecently) {
            while (!sentRecently.isEmpty() && (now - sentRecently.peekFirst().timeMs()) > ECHO_WINDOW_MS) {
                sentRecently.removeFirst();
            }
            for (SentEntry entry : sentRecently) {
                if (msg.contains(entry.text())) {
                    return true;
                }
            }
        }
        String lower = msg.toLowerCase(Locale.ROOT);
        String nameLower = myName.toLowerCase(Locale.ROOT);
        return lower.startsWith("<" + nameLower + ">")
                || lower.startsWith("[" + nameLower + "]")
                || lower.startsWith(nameLower + ":")
                || lower.startsWith(nameLower + " >");
    }

    private boolean isDuplicateRecentPublicChat(String clean, long now) {
        String norm = clean.toLowerCase(Locale.ROOT).replaceAll("\\.\\.\\.$", "").trim();
        if (norm.length() < 8) return false;
        synchronized (recentPublicChats) {
            while (!recentPublicChats.isEmpty() && (now - recentPublicChats.peekFirst().timeMs()) > DEDUPE_WINDOW_MS) {
                recentPublicChats.removeFirst();
            }
            for (SentEntry e : recentPublicChats) {
                String prev = e.text().replaceAll("\\.\\.\\.$", "").trim();
                if (prev.equals(norm)
                        || (norm.length() >= 20 && prev.startsWith(norm))
                        || (prev.length() >= 20 && norm.startsWith(prev))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Quita saltos de linea y / # . iniciales (para que no se interpreten como comandos). */
    private static String clean(String raw) {
        if (raw == null) return "";
        String clean = raw.replace("§", "").replaceAll("[\\r\\n]+", " ").trim();
        while (clean.startsWith("/") || clean.startsWith("#") || clean.startsWith(".")) {
            clean = clean.substring(1).trim();
        }
        return clean;
    }

    private static void localFeedback(String msg) {
        ClankyLog.info("FEEDBACK", msg == null ? "" : msg.replaceAll("§.", ""));
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.inGameHud != null) {
            client.inGameHud.getChatHud().addMessage(Text.literal(msg));
        }
    }
}
