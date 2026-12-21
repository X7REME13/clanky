package com.localai.baritoneai.game;

import com.localai.baritoneai.ClankyLog;
import net.minecraft.client.MinecraftClient;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Login automatico con EasyAuth (/register y /login). La contrasena sale del archivo secreto
 * y nunca se loguea: ClankyLog solo ve el texto generico.
 */
public final class EasyAuth {
    private static final int MAX_ATTEMPTS = 3;
    private static final long MIN_ATTEMPT_GAP_MS = 4000L;
    private static final long PENDING_TIMEOUT_MS = 15000L;

    private final Path secretPath;
    private boolean pending;
    private int attempts;
    private long lastAttemptMs;
    private long lastPromptMs;

    public EasyAuth(Path secretPath) {
        this.secretPath = secretPath;
    }

    public synchronized void reset() {
        pending = false;
        attempts = 0;
        lastAttemptMs = 0L;
        lastPromptMs = 0L;
    }

    public synchronized boolean isPending() {
        return pending;
    }

    /** True si el mensaje era de autenticacion (y no debe seguir procesandose). */
    public synchronized boolean onSystemMessage(MinecraftClient client, String clean) {
        String lower = clean.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();

        if (lower.contains("/register")) {
            pending = true;
            lastPromptMs = now;
            if (attempts < MAX_ATTEMPTS && (now - lastAttemptMs) >= MIN_ATTEMPT_GAP_MS) {
                String pw = readSecret();
                if (pw != null) {
                    lastAttemptMs = now;
                    attempts++;
                    ClankyLog.out("[BaritoneAI] EasyAuth detectado: enviando /register (contrasena oculta).");
                    sendCommand(client, "register " + pw + " " + pw);
                } else {
                    ClankyLog.err("[BaritoneAI] EasyAuth requiere /register pero falta .clanky_auth.");
                }
            }
            return true;
        }

        if (lower.contains("/login")) {
            pending = true;
            lastPromptMs = now;
            if (attempts < MAX_ATTEMPTS && (now - lastAttemptMs) >= MIN_ATTEMPT_GAP_MS) {
                String pw = readSecret();
                if (pw != null) {
                    lastAttemptMs = now;
                    attempts++;
                    ClankyLog.out("[BaritoneAI] EasyAuth detectado: enviando /login (contrasena oculta).");
                    sendCommand(client, "login " + pw);
                } else {
                    ClankyLog.err("[BaritoneAI] EasyAuth requiere /login pero falta .clanky_auth.");
                }
            }
            return true;
        }

        if (lower.contains("successfully registered")
                || lower.contains("successfully authenticated")
                || lower.contains("now authenticated")
                || lower.contains("logged in")
                || lower.contains("valid session")
                || lower.contains("account registered")
                || lower.contains("already authenticated")
                || lower.contains("registrado")
                || lower.contains("autenticado")) {
            if (pending || attempts > 0) {
                ClankyLog.out("[BaritoneAI] EasyAuth completado correctamente.");
                pending = false;
            }
            return true;
        }

        return false;
    }

    /** Si hubo intentos y pasaron 15 s sin nuevos prompts, asume sesion autenticada. */
    public synchronized void tick() {
        if (!pending) return;
        if (attempts > 0 && lastPromptMs > 0L && (System.currentTimeMillis() - lastPromptMs) > PENDING_TIMEOUT_MS) {
            pending = false;
            ClankyLog.out("[BaritoneAI] EasyAuth: sin nuevos prompts tras 15s, asumiendo sesion autenticada.");
        }
    }

    private static void sendCommand(MinecraftClient client, String command) {
        client.execute(() -> {
            if (client.getNetworkHandler() != null) {
                client.getNetworkHandler().sendChatCommand(command);
            }
        });
    }

    private String readSecret() {
        try {
            if (secretPath == null || !Files.exists(secretPath)) return null;
            String secret = Files.readString(secretPath, StandardCharsets.UTF_8).trim();
            if (secret.length() < 6) return null;
            for (int i = 0; i < secret.length(); i++) {
                if (Character.isWhitespace(secret.charAt(i))) return null;
            }
            return secret;
        } catch (Exception e) {
            return null;
        }
    }
}
