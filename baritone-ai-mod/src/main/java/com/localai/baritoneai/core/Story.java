package com.localai.baritoneai.core;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * La historia de Clanky. Separa lo que paso de verdad (hechos, que anota el codigo) de lo que inventa
 * (relatos y lore, que escribe el modelo): el modelo nunca puede cambiar un hecho.
 */
public class Story {
    static final int MAX_MEMORIES = 200;
    static final int MAX_LORE = 60;
    /** Lo primero que invento es la base de su historia: no se olvida aunque se llene. */
    static final int FOUNDING_LORE = 12;
    static final int MAX_PEOPLE = 100;

    public static class Entry {
        public String when = "";
        public String fact = "";
        /** Como lo cuenta el; vacio si todavia no lo conto. */
        public String tale = "";

        public Entry() {}

        Entry(String when, String fact) {
            this.when = when;
            this.fact = fact;
        }

        String line() {
            return when + ": " + (tale.isEmpty() ? fact : tale);
        }
    }

    public static class Data {
        public int chapters;
        public List<Entry> memories = new ArrayList<>();
        public List<String> lore = new ArrayList<>();
        /** Jugador -> cuantas veces le pidio algo. */
        public Map<String, Integer> people = new LinkedHashMap<>();
        public List<String> biomes = new ArrayList<>();
    }

    private Data data;
    /** El ultimo capitulo cerrado, para que el modelo lo cuente. */
    private Entry untold;

    public Story(Data data) {
        this.data = data;
    }

    public Data data() {
        return data;
    }

    /** Anota algo que paso de verdad. */
    public Entry remember(String when, String fact) {
        List<Entry> m = data.memories;
        if (!m.isEmpty() && m.get(m.size() - 1).fact.equals(fact)) return m.get(m.size() - 1);
        Entry e = new Entry(when, fact);
        m.add(e);
        while (m.size() > MAX_MEMORIES) m.remove(0);
        return e;
    }

    public void closeChapter(String when, String title, String outcome) {
        data.chapters++;
        untold = remember(when, "aventura \"" + title + "\": " + outcome);
    }

    /** El relato del ultimo capitulo cerrado. El hecho queda guardado aparte. */
    public void tell(String tale) {
        if (untold != null && tale != null && !tale.isBlank()) untold.tale = tale.trim();
        untold = null;
    }

    public String untoldFact() {
        return untold == null ? "" : untold.fact;
    }

    /** true si es lore nuevo. */
    public boolean addLore(String text) {
        if (text == null || text.isBlank()) return false;
        Set<String> words = words(text);
        for (String l : data.lore) {
            Set<String> other = words(l);
            Set<String> common = new HashSet<>(words);
            common.retainAll(other);
            // Casi las mismas palabras: es lo mismo dicho otra vez
            if (l.equalsIgnoreCase(text.trim()) || (!words.isEmpty() && common.size() >= 0.7 * Math.max(words.size(), other.size()))) return false;
        }
        data.lore.add(text.trim());
        while (data.lore.size() > MAX_LORE) data.lore.remove(FOUNDING_LORE);
        return true;
    }

    public void asked(String player) {
        data.people.merge(player, 1, Integer::sum);
        while (data.people.size() > MAX_PEOPLE) data.people.remove(data.people.keySet().iterator().next());
    }

    /** true la primera vez que pisa ese bioma. */
    public boolean discover(String when, String biome) {
        if (biome == null || biome.isBlank() || data.biomes.contains(biome)) return false;
        data.biomes.add(biome);
        remember(when, "conoci por primera vez: " + biome.replace('_', ' '));
        return true;
    }

    /** Lo que mas viene al caso: primero lo que comparte palabras con topic, despues lo mas nuevo. */
    public String digest(String topic, int memories, int lore) {
        StringBuilder sb = new StringBuilder();
        List<String> l = pick(data.lore, topic, lore);
        if (!l.isEmpty()) sb.append("LORE (inventado por vos):\n- ").append(String.join("\n- ", l)).append('\n');
        List<String> m = pick(data.memories.stream().map(Entry::line).toList(), topic, memories);
        if (!m.isEmpty()) sb.append("RECUERDOS (pasaron de verdad):\n- ").append(String.join("\n- ", m)).append('\n');
        if (!data.people.isEmpty()) {
            List<String> p = new ArrayList<>();
            data.people.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(5)
                    .forEach(e -> p.add(e.getKey() + " (" + e.getValue() + " pedidos)"));
            sb.append("GENTE: ").append(String.join(", ", p)).append('\n');
        }
        return sb.toString().trim();
    }

    private static List<String> pick(List<String> all, String topic, int max) {
        Set<String> wanted = words(topic);
        List<Integer> chosen = new ArrayList<>();
        if (!wanted.isEmpty()) {
            for (int i = all.size() - 1; i >= 0 && chosen.size() < (max + 1) / 2; i--) {
                Set<String> w = words(all.get(i));
                w.retainAll(wanted);
                if (!w.isEmpty()) chosen.add(i);
            }
        }
        for (int i = all.size() - 1; i >= 0 && chosen.size() < max; i--) if (!chosen.contains(i)) chosen.add(i);
        return chosen.stream().sorted().map(all::get).toList();
    }

    /** Palabras de 4 letras o mas, sin tildes ni mayusculas. */
    static Set<String> words(String s) {
        Set<String> out = new HashSet<>();
        if (s == null) return out;
        String plain = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        for (String w : plain.split("[^a-z0-9]+")) if (w.length() >= 4) out.add(w);
        return out;
    }

    public static String when(long day, long timeOfDay) {
        long t = Math.floorMod(timeOfDay, 24_000L);
        return "dia " + (day + 1) + (t < 6000 ? " a la mañana" : t < 12_000 ? " a la tarde" : " a la noche");
    }
}
