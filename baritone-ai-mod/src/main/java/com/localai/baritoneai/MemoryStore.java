package com.localai.baritoneai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MemoryStore {
    public static final Path MEMORY_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/clanky_memory.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type LIST_TYPE = new TypeToken<List<MemoryEntry>>() {}.getType();

    public static class MemoryEntry {
        public int id;
        public String text;
        public String category;
        public int score;
        public int uses;
        public boolean hasPos;
        public int x, y, z;
        public long createdAtMs;
        public long lastUsedMs;
    }

    static final int MAX_ENTRIES = 80;
    static final int MIN_SCORE = -5;
    static final int MAX_SCORE = 20;
    /** Parecido minimo (Jaccard de palabras) para considerar que dos memorias son la misma leccion. */
    static final double SAME_LESSON_SIMILARITY = 0.8;

    static int clampScore(int score) {
        return Math.max(MIN_SCORE, Math.min(MAX_SCORE, score));
    }

    /** Palabras normalizadas: minusculas, sin tildes ni signos. */
    static Set<String> lessonWords(String text) {
        Set<String> words = new HashSet<>();
        if (text == null) return words;
        String norm = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
        if (norm.isEmpty()) return words;
        words.addAll(Arrays.asList(norm.split("\\s+")));
        return words;
    }

    /**
     * Dos textos son la misma leccion si comparten casi todas las palabras. Antes alcanzaba con que
     * compartieran los primeros 18 caracteres, y lecciones distintas que empezaban igual ("Evitar zonas con ...")
     * terminaban sumando votos a una sola.
     */
    static boolean isSameLesson(String a, String b) {
        Set<String> wa = lessonWords(a);
        Set<String> wb = lessonWords(b);
        if (wa.isEmpty() || wb.isEmpty()) return false;
        Set<String> inter = new HashSet<>(wa);
        inter.retainAll(wb);
        Set<String> union = new HashSet<>(wa);
        union.addAll(wb);
        return (double) inter.size() / union.size() >= SAME_LESSON_SIMILARITY;
    }

    /**
     * Borra la memoria mas debil (menor puntaje; a igual puntaje, la usada hace mas tiempo), sin tocar keep.
     * Antes se borraba la de menor puntaje sin excepciones, que solia ser la recien agregada.
     */
    static void evictWeakest(List<MemoryEntry> list, MemoryEntry keep) {
        MemoryEntry weakest = null;
        for (MemoryEntry e : list) {
            if (e == keep) continue;
            if (weakest == null || e.score < weakest.score
                    || (e.score == weakest.score && e.lastUsedMs < weakest.lastUsedMs)) {
                weakest = e;
            }
        }
        if (weakest != null) list.remove(weakest);
    }

    private final List<MemoryEntry> entries = new ArrayList<>();
    private int nextId = 1;

    public synchronized void load() {
        entries.clear();
        nextId = 1;
        if (!Files.exists(MEMORY_PATH)) return;
        try (Reader r = Files.newBufferedReader(MEMORY_PATH, StandardCharsets.UTF_8)) {
            List<MemoryEntry> loaded = GSON.fromJson(r, LIST_TYPE);
            if (loaded != null) {
                for (MemoryEntry e : loaded) {
                    if (e != null && e.text != null && !e.text.isBlank()) {
                        e.score = clampScore(e.score);
                        entries.add(e);
                        if (e.id >= nextId) nextId = e.id + 1;
                    }
                }
            }
        } catch (Exception ex) {
            System.err.println("[BaritoneAI] Error cargando memorias: " + ex.getMessage());
        }
    }

    public synchronized void save() {
        try {
            Path parent = MEMORY_PATH.getParent();
            if (parent != null) Files.createDirectories(parent);
            try (Writer w = Files.newBufferedWriter(MEMORY_PATH, StandardCharsets.UTF_8)) {
                GSON.toJson(entries, w);
            }
        } catch (Exception ex) {
            System.err.println("[BaritoneAI] Error guardando memorias: " + ex.getMessage());
        }
    }

    public synchronized MemoryEntry addOrUpvote(String text, String category, boolean hasPos, int x, int y, int z) {
        String clean = (text == null) ? "" : text.replaceAll("[\\r\\n]+", " ").trim();
        if (clean.length() < 4) return null;
        if (clean.length() > 140) clean = clean.substring(0, 140);
        long now = System.currentTimeMillis();
        for (MemoryEntry e : entries) {
            if (isSameLesson(e.text, clean)) {
                e.score = clampScore(e.score + 1);
                e.lastUsedMs = now;
                save();
                return e;
            }
        }
        MemoryEntry ne = new MemoryEntry();
        ne.id = nextId++;
        ne.text = clean;
        ne.category = (category == null || category.isBlank()) ? "leccion" : category.trim().toLowerCase(Locale.ROOT);
        ne.score = 1;
        ne.uses = 0;
        ne.hasPos = hasPos;
        ne.x = x; ne.y = y; ne.z = z;
        ne.createdAtMs = now;
        ne.lastUsedMs = now;
        entries.add(ne);
        if (entries.size() > MAX_ENTRIES) {
            evictWeakest(entries, ne);
        }
        save();
        return ne;
    }

    public synchronized boolean vote(int id, int delta) {
        for (MemoryEntry e : entries) {
            if (e.id == id) {
                e.score = clampScore(e.score + delta);
                e.lastUsedMs = System.currentTimeMillis();
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized boolean delete(int id) {
        boolean removed = entries.removeIf(e -> e.id == id);
        if (removed) save();
        return removed;
    }

    public synchronized void autoVoteRecent(int delta) {
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (MemoryEntry e : entries) {
            if ((now - e.lastUsedMs) < 90000L && e.uses > 0) {
                e.score = clampScore(e.score + delta);
                changed = true;
            }
        }
        if (changed) save();
    }

    public synchronized List<MemoryEntry> getTopRelevant(int px, int pz, int limit) {
        List<MemoryEntry> pool = new ArrayList<>();
        for (MemoryEntry e : entries) {
            if (e.score > -2) pool.add(e);
        }
        pool.sort((a, b) -> {
            double sa = a.score * 2.0 + (a.hasPos ? Math.max(0.0, 2.0 - Math.hypot(a.x - px, a.z - pz) / 80.0) : 0.0);
            double sb = b.score * 2.0 + (b.hasPos ? Math.max(0.0, 2.0 - Math.hypot(b.x - px, b.z - pz) / 80.0) : 0.0);
            return Double.compare(sb, sa);
        });
        long now = System.currentTimeMillis();
        List<MemoryEntry> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, pool.size()); i++) {
            MemoryEntry e = pool.get(i);
            e.uses++;
            e.lastUsedMs = now;
            out.add(e);
        }
        return out;
    }

    public synchronized String formatForPrompt(int px, int pz, int limit) {
        List<MemoryEntry> top = getTopRelevant(px, pz, limit);
        if (top.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("- Memorias aprendidas (prioriza las de mayor puntaje):\n");
        for (MemoryEntry e : top) {
            sb.append("  [id=").append(e.id).append(" +").append(e.score).append("] ").append(e.text);
            if (e.hasPos) sb.append(" (").append(e.x).append(",").append(e.y).append(",").append(e.z).append(")");
            sb.append("\n");
        }
        return sb.toString();
    }

    public synchronized String formatAllSummary() {
        if (entries.isEmpty()) return "Sin memorias guardadas aun.";
        List<MemoryEntry> sorted = new ArrayList<>(entries);
        sorted.sort((a, b) -> Integer.compare(b.score, a.score));
        StringBuilder sb = new StringBuilder("Memorias (").append(sorted.size()).append("):");
        for (int i = 0; i < Math.min(12, sorted.size()); i++) {
            MemoryEntry e = sorted.get(i);
            sb.append("\n #").append(e.id).append(" [").append(e.score >= 0 ? "+" : "").append(e.score).append("] ").append(e.text);
        }
        return sb.toString();
    }
}
