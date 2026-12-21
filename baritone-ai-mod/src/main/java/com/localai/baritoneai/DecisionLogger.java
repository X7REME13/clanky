package com.localai.baritoneai;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class DecisionLogger {
    public static final Path LOG_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/clanky_decisions.log");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Object LOCK = new Object();

    private DecisionLogger() {}

    public static void log(String tag, String detail) {
        String cleanTag = (tag == null || tag.isBlank()) ? "INFO" : tag.trim().toUpperCase();
        String cleanDetail = (detail == null) ? "" : detail.replaceAll("[\\r\\n]+", " ").trim();
        String line = "[" + LocalTime.now().format(TIME_FMT) + "] [" + cleanTag + "] " + cleanDetail + System.lineSeparator();
        ClankyLog.info(cleanTag, cleanDetail); // tambien a la consola (logs/latest.log de Minecraft)
        synchronized (LOCK) {
            try {
                Path parent = LOG_PATH.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(LOG_PATH, line, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception e) {
                ClankyLog.warnRateLimited("decision-log", 60000L, "LOG", "No pude escribir " + LOG_PATH, e);
            }
        }
    }
}
