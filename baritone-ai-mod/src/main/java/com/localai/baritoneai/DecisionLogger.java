package com.localai.baritoneai;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * clanky_decisions.log. El juego solo encola la linea; un hilo aparte la escribe (antes se abria y cerraba
 * el archivo en el hilo del juego por cada linea). Si la cola se llena se descartan lineas, nunca se traba el juego.
 */
public final class DecisionLogger {
    public static final Path LOG_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/clanky_decisions.log");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final BlockingQueue<String> QUEUE = new LinkedBlockingQueue<>(10_000);
    private static volatile long dropped = 0L;

    static {
        Thread writer = new Thread(DecisionLogger::writerLoop, "clanky-decision-log");
        writer.setDaemon(true);
        writer.start();
        // Al cerrar el juego, escribir lo que quede en la cola
        Runtime.getRuntime().addShutdownHook(new Thread(DecisionLogger::flushRemaining, "clanky-decision-log-flush"));
    }

    private DecisionLogger() {}

    static String formatLine(LocalTime time, String tag, String detail) {
        String cleanTag = (tag == null || tag.isBlank()) ? "INFO" : tag.trim().toUpperCase();
        String cleanDetail = (detail == null) ? "" : detail.replaceAll("[\\r\\n]+", " ").trim();
        return "[" + time.format(TIME_FMT) + "] [" + cleanTag + "] " + cleanDetail;
    }

    public static void log(String tag, String detail) {
        String line = formatLine(LocalTime.now(), tag, detail);
        ClankyLog.info((tag == null || tag.isBlank()) ? "INFO" : tag.trim().toUpperCase(),
                detail == null ? "" : detail); // tambien a la consola (logs/latest.log de Minecraft)
        if (!QUEUE.offer(line)) {
            dropped++;
        }
    }

    private static void writerLoop() {
        List<String> batch = new ArrayList<>();
        while (true) {
            try {
                String first = QUEUE.poll(1, TimeUnit.SECONDS);
                if (first == null) continue;
                batch.add(first);
                QUEUE.drainTo(batch, 500);
                writeBatch(batch);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                ClankyLog.warnRateLimited("decision-log", 60000L, "LOG", "No pude escribir " + LOG_PATH, t);
            } finally {
                batch.clear();
            }
        }
    }

    private static void flushRemaining() {
        List<String> rest = new ArrayList<>();
        QUEUE.drainTo(rest);
        try {
            writeBatch(rest);
        } catch (Exception ignored) {
            // cerrando el juego: no hay donde avisar
        }
    }

    private static synchronized void writeBatch(List<String> lines) throws Exception {
        if (lines.isEmpty() && dropped == 0) return;
        Path parent = LOG_PATH.getParent();
        if (parent != null) Files.createDirectories(parent);
        try (BufferedWriter w = Files.newBufferedWriter(LOG_PATH, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            if (dropped > 0) {
                w.write(formatLine(LocalTime.now(), "LOG", dropped + " lineas descartadas (cola llena)"));
                w.newLine();
                dropped = 0;
            }
            for (String l : lines) {
                w.write(l);
                w.newLine();
            }
        }
    }
}
