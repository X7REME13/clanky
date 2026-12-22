package com.localai.baritoneai.game;

import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.ClankyLog;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Procesa cada mensaje del chat o de sistema: autenticacion, tumbas, muertes, ordenes y charla.
 * No decide nada: avisa al {@link Listener}.
 */
public final class ChatHandler {

    public interface Listener {
        void onOrder(ChatOrders.Command cmd, String player);

        void onTalk(String player, String message);

        /** Un jugador autorizado le hablo por su nombre y no es una orden exacta: puede ser un pedido en palabras. */
        void onRequest(String player, String message);

        /** Alguien sin permiso quiso darle una orden. */
        default void onRefused(String player) {}

        void onDeathMessage(String text);

        /** Algo que le paso a otro jugador: entro, se fue, murio o saco un logro. */
        default void onServerEvent(String text) {}

        void onGrave(int x, int y, int z, String dim);
    }

    private static final Pattern CHAT_SENDER_PATTERN = Pattern.compile(
            "^(?:<([^>\\s]{2,20})>|\\[([^\\]\\s]{2,20})\\]|([A-Za-z0-9_]{2,20}):)\\s*(.+)$");
    private static final Pattern YIGD_GRAVE_PATTERN = Pattern.compile(
            "Your grave is located at X:\\s*(-?\\d+)\\s*/\\s*Y:\\s*(-?\\d+)\\s*/\\s*Z:\\s*(-?\\d+)\\s*/\\s*([a-z0-9_.:-]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern JOIN_MESSAGE_PATTERN = Pattern.compile(
            "^([A-Za-z0-9_]{2,16}) (?:joined the game|se ha unido a la partida|se unio a la partida|se unió a la partida)$");

    private static final long DEDUPE_WINDOW_MS = 2000L;
    private static final long IGNORED_ORDER_LOG_MS = 60000L;

    private final Supplier<AiConfig> config;
    private final EasyAuth auth;
    private final ChatSender sender;
    private final Listener listener;

    private final Deque<Long> pendingJoinGreetings = new ArrayDeque<>();
    private String lastInboundMsg = null;
    private long lastInboundMs = 0L;
    private long lastIgnoredOrderLogMs = 0L;

    public ChatHandler(Supplier<AiConfig> config, EasyAuth auth, ChatSender sender, Listener listener) {
        this.config = config;
        this.auth = auth;
        this.sender = sender;
        this.listener = listener;
    }

    /**
     * Punto de entrada. explicitSender es el remitente del canal firmado (puede venir vacio).
     * fromGameEvent=true para mensajes de sistema/overlay; el caller debe descartar los overlay.
     */
    public void onMessage(MinecraftClient client, Text message, String explicitSender, boolean fromGameEvent) {
        if (client == null || message == null) return;
        if (fromGameEvent) {
            detectJoin(client, message);
        }
        process(client, message.getString(), explicitSender == null ? "" : explicitSender, fromGameEvent);
    }

    /** Manda los saludos de ingreso vencidos. No habla mientras EasyAuth este pendiente. */
    public void tick(MinecraftClient client) {
        if (client == null || client.player == null) return;
        auth.tick();
        if (auth.isPending()) return;

        long now = System.currentTimeMillis();
        while (true) {
            synchronized (pendingJoinGreetings) {
                Long due = pendingJoinGreetings.peekFirst();
                if (due == null || due > now) return;
                pendingJoinGreetings.removeFirst();
            }
            sender.sendGreeting(client, config.get().joinGreeting);
        }
    }

    /** Al desconectar: olvida autenticacion, saludos pendientes y el dedupe. */
    public void reset() {
        auth.reset();
        synchronized (pendingJoinGreetings) {
            pendingJoinGreetings.clear();
        }
        lastInboundMsg = null;
        lastInboundMs = 0L;
    }

    /** Nombre del jugador que entro al servidor, o null. Usa la clave de traduccion y, si llega texto plano, ingles y español. */
    public static String extractJoinedPlayer(Text message) {
        if (message == null) return null;
        if (message.getContent() instanceof TranslatableTextContent tr
                && (tr.getKey().equals("multiplayer.player.joined")
                || tr.getKey().equals("multiplayer.player.joined.renamed"))) {
            Object[] args = tr.getArgs();
            if (args.length > 0 && args[0] != null) {
                String name = (args[0] instanceof Text t) ? t.getString() : String.valueOf(args[0]);
                name = name.trim();
                return name.isEmpty() ? null : name;
            }
            return null;
        }
        return extractJoinedPlayer(message.getString());
    }

    public static String extractJoinedPlayer(String plain) {
        if (plain == null) return null;
        Matcher m = JOIN_MESSAGE_PATTERN.matcher(plain.replaceAll("§.", "").trim());
        return m.matches() ? m.group(1) : null;
    }

    private void detectJoin(MinecraftClient client, Text message) {
        AiConfig cfg = config.get();
        if (cfg.joinGreeting == null || cfg.joinGreeting.isBlank()) return;
        if (client.player == null) return;
        String joined = extractJoinedPlayer(message);
        if (joined == null || joined.equalsIgnoreCase(client.player.getName().getString())) return;
        long dueMs = System.currentTimeMillis() + cfg.joinGreetingDelaySeconds * 1000L;
        synchronized (pendingJoinGreetings) {
            pendingJoinGreetings.addLast(dueMs);
        }
        ClankyLog.info("SALUDO", joined + " entro al servidor; saludo en " + cfg.joinGreetingDelaySeconds + "s");
    }

    private void process(MinecraftClient client, String rawText, String explicitSender, boolean fromGameEvent) {
        String clean = rawText.replaceAll("§.", "").trim();
        if (clean.isEmpty()) return;
        if (clean.startsWith("[BaritoneAI")) return;
        ClankyLog.info(fromGameEvent ? "CHAT_SISTEMA" : "CHAT_IN",
                (explicitSender.isEmpty() ? "" : "<" + explicitSender + "> ") + clip(clean, 240));

        if (client.player == null) return;

        long now = System.currentTimeMillis();
        if (clean.equals(lastInboundMsg) && (now - lastInboundMs) < DEDUPE_WINDOW_MS) {
            return;
        }
        lastInboundMsg = clean;
        lastInboundMs = now;

        String detectedSender = explicitSender;
        String bodyText = clean;
        Matcher m = CHAT_SENDER_PATTERN.matcher(clean);
        if (m.matches()) {
            if (detectedSender.isEmpty()) {
                if (m.group(1) != null) detectedSender = m.group(1);
                else if (m.group(2) != null) detectedSender = m.group(2);
                else if (m.group(3) != null) detectedSender = m.group(3);
            }
            if (m.group(4) != null) {
                bodyText = m.group(4).trim();
            }
        }

        boolean isSystemMsg = fromGameEvent && detectedSender.isEmpty();
        if (isSystemMsg && auth.onSystemMessage(client, clean)) {
            return;
        }
        if (auth.isPending()) {
            return;
        }

        String myName = client.player.getName().getString();
        if (isSystemMsg) {
            Matcher gm = YIGD_GRAVE_PATTERN.matcher(clean);
            if (gm.find()) {
                try {
                    int gx = Integer.parseInt(gm.group(1));
                    int gy = Integer.parseInt(gm.group(2));
                    int gz = Integer.parseInt(gm.group(3));
                    String gdim = gm.group(4).trim();
                    listener.onGrave(gx, gy, gz, gdim);
                } catch (NumberFormatException ignored) {
                }
                return;
            }
            String lowerSys = clean.toLowerCase(Locale.ROOT);
            if (lowerSys.startsWith(myName.toLowerCase(Locale.ROOT) + " ") && looksLikeDeathBroadcast(lowerSys)) {
                listener.onDeathMessage(clean);
                return;
            }
            if (isServerEvent(clean, lowerSys)) listener.onServerEvent(clean);
            if (isIgnoredSystemBroadcast(clean, myName)) {
                return;
            }
        }

        if (!detectedSender.isEmpty() && detectedSender.equalsIgnoreCase(myName)) {
            return;
        }
        if (sender.isSelfEcho(clean, myName)) {
            return;
        }

        AiConfig cfg = config.get();
        String lower = clean.toLowerCase(Locale.ROOT);
        String triggerLower = cfg.triggerWord.toLowerCase(Locale.ROOT);
        boolean mentioned = lower.contains(triggerLower) || lower.contains(myName.toLowerCase(Locale.ROOT));

        if (mentioned) {
            String body = stripTriggerPrefix(bodyText, cfg.triggerWord, myName);
            ChatOrders.Command cmd = ChatOrders.parse(body);
            if (cmd != null) {
                // Seguridad: solo vale el remitente que informa el server; el nombre escrito en el texto se puede falsificar
                if (!fromGameEvent && cfg.isChatController(explicitSender)) {
                    listener.onOrder(cmd, explicitSender);
                } else {
                    if (!explicitSender.isEmpty()) listener.onRefused(explicitSender);
                    logIgnoredOrder(detectedSender, fromGameEvent);
                }
                return;
            }
            if (!fromGameEvent && cfg.isChatController(explicitSender)) {
                listener.onRequest(explicitSender, bodyText);
                return;
            }
        }

        if (!detectedSender.isEmpty()
                && (cfg.listenMode.equals("all") || (cfg.listenMode.equals("trigger") && mentioned))) {
            ClankyLog.out("[BaritoneAI] Trigger chat activado por '" + clean + "'");
            listener.onTalk(detectedSender, bodyText);
        }
    }

    private void logIgnoredOrder(String player, boolean fromGameEvent) {
        long now = System.currentTimeMillis();
        if (now - lastIgnoredOrderLogMs < IGNORED_ORDER_LOG_MS) return;
        lastIgnoredOrderLogMs = now;
        String why = fromGameEvent ? "llego como mensaje de sistema" : "remitente no controlador o sin verificar";
        ClankyLog.info("ORDEN", "Orden ignorada de '" + player + "' (" + why + ").");
    }

    /** ClankyLog.clip es package-private; copia local para el log de chat. */
    private static String clip(String s, int max) {
        String one = s.replaceAll("[\\r\\n]+", " ").trim();
        return one.length() <= max ? one : one.substring(0, max) + "...(+" + (one.length() - max) + "c)";
    }

    /** Saca el nombre del bot, el jugador y el trigger del texto, para que el parser vea solo la orden. */
    private static String stripTriggerPrefix(String bodyText, String triggerWord, String playerName) {
        if (bodyText == null) return "";
        String s = bodyText.toLowerCase(Locale.ROOT).trim();
        if (playerName != null && !playerName.isBlank()) {
            String pn = Pattern.quote(playerName.toLowerCase(Locale.ROOT));
            s = s.replaceAll("\\b" + pn + "\\b", " ");
        }
        if (triggerWord != null && !triggerWord.isBlank()) {
            String tr = Pattern.quote(triggerWord.toLowerCase(Locale.ROOT));
            s = s.replaceAll("\\b" + tr + "\\b", " ");
        }
        return s.replaceAll("[,:!¡?¿]+", " ").trim().replaceAll("\\s+", " ");
    }

    private static boolean isIgnoredSystemBroadcast(String cleanMsg, String playerName) {
        if (cleanMsg == null || cleanMsg.isBlank()) return true;
        String lower = cleanMsg.toLowerCase(Locale.ROOT).trim();
        if (lower.endsWith("joined the game") || lower.endsWith("left the game")) {
            return true;
        }
        if (lower.contains("has made the advancement")
                || lower.contains("has completed the challenge")
                || lower.contains("has reached the goal")
                || lower.contains("ha conseguido el progreso")
                || lower.contains("ha completado el desafio")
                || lower.contains("ha alcanzado el objetivo")) {
            return true;
        }
        return lower.startsWith("your grave is located at")
                || lower.startsWith("tu tumba esta en")
                || lower.startsWith("[baritone]");
    }

    private static final Pattern STARTS_WITH_PLAYER = Pattern.compile("^[A-Za-z0-9_]{2,16} .*");

    static boolean isServerEvent(String clean, String lower) {
        if (!STARTS_WITH_PLAYER.matcher(clean).matches()) return false;
        return JOIN_MESSAGE_PATTERN.matcher(clean).matches() || lower.endsWith("left the game")
                || lower.contains("has made the advancement") || lower.contains("ha conseguido el progreso")
                || lower.contains("has completed the challenge") || lower.contains("has reached the goal")
                || looksLikeDeathBroadcast(lower);
    }

    private static boolean looksLikeDeathBroadcast(String lowerSys) {
        return lowerSys.contains("slain") || lowerSys.contains("shot")
                || lowerSys.contains("blown up") || lowerSys.contains("drowned")
                || lowerSys.contains("fell") || lowerSys.contains("lava")
                || lowerSys.contains("burnt") || lowerSys.contains("burned")
                || lowerSys.contains("died") || lowerSys.contains("killed")
                || lowerSys.contains("suffocated") || lowerSys.contains("starved")
                || lowerSys.contains("withered") || lowerSys.contains("hit the ground")
                || lowerSys.contains("pricked") || lowerSys.contains("squished")
                || lowerSys.contains("kinetic") || lowerSys.contains("magic")
                || lowerSys.contains("stung") || lowerSys.contains("frozen");
    }
}
