package com.localai.baritoneai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Logs por consola: van al log real de Minecraft (logs/latest.log de la instancia) con hora, hilo y nivel.
 * Uso: ClankyLog.info("BARITONE", "goto 10 20"). Nunca loguear la contrasena de EasyAuth: redact() la tapa.
 */
public final class ClankyLog {
    private static final Logger LOG = LoggerFactory.getLogger("Clanky");
    private static final Map<String, Long> LAST_RATE_LIMITED = new ConcurrentHashMap<>();
    private static final Pattern AUTH_CMD = Pattern.compile("(?i)(/?\\b(?:login|register|l|reg)\\s+)\\S+(\\s+\\S+)?");
    private static final String PREFIX = "[BaritoneAI] ";

    private ClankyLog() {}

    public static void info(String area, String msg) {
        LOG.info("[{}] {}", area, redact(msg));
    }

    public static void warn(String area, String msg) {
        LOG.warn("[{}] {}", area, redact(msg));
    }

    public static void warn(String area, String msg, Throwable t) {
        LOG.warn("[{}] {}: {}", area, redact(msg), describe(t));
    }

    public static void debug(String area, String msg) {
        LOG.debug("[{}] {}", area, redact(msg));
    }

    /** Como warn, pero como mucho una vez cada intervalMs por clave (para errores que pueden repetirse cada tick). */
    public static void warnRateLimited(String key, long intervalMs, String area, String msg, Throwable t) {
        long now = System.currentTimeMillis();
        Long last = LAST_RATE_LIMITED.get(key);
        if (last != null && (now - last) < intervalMs) return;
        LAST_RATE_LIMITED.put(key, now);
        if (t != null) warn(area, msg, t);
        else warn(area, msg);
    }

    /** Reemplazo de System.out.println("[BaritoneAI] ..."): mismo texto, pero al logger de Minecraft. */
    public static void out(String msg) {
        info("MOD", stripPrefix(msg));
    }

    /** Reemplazo de System.err.println("[BaritoneAI] ..."). */
    public static void err(String msg) {
        warn("MOD", stripPrefix(msg));
    }

    static String stripPrefix(String msg) {
        if (msg == null) return "";
        return msg.startsWith(PREFIX) ? msg.substring(PREFIX.length()) : msg;
    }

    /** Tapa argumentos de /login y /register por si alguna vez llegan a un log. */
    static String redact(String msg) {
        if (msg == null) return "";
        return AUTH_CMD.matcher(msg).replaceAll("$1***");
    }

    static String describe(Throwable t) {
        if (t == null) return "";
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String m = root.getMessage();
        return root.getClass().getSimpleName() + (m == null ? "" : (": " + m));
    }

    /** Quien llamo (primer metodo fuera de ClankyLog/BaritoneBridge), para saber que modulo mando un comando. */
    static String caller() {
        return StackWalker.getInstance().walk(frames -> frames
                .filter(f -> !f.getClassName().endsWith(".ClankyLog") && !f.getClassName().endsWith(".BaritoneBridge"))
                .findFirst()
                .map(f -> f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1)
                        + "." + f.getMethodName() + ":" + f.getLineNumber())
                .orElse("?"));
    }

    /** Corta textos largos para la consola sin perder el final (util para respuestas del LLM). */
    static String clip(String s, int max) {
        if (s == null) return "";
        String one = s.replaceAll("[\\r\\n]+", " ").trim();
        return one.length() <= max ? one : one.substring(0, max) + "...(+" + (one.length() - max) + "c)";
    }
}
