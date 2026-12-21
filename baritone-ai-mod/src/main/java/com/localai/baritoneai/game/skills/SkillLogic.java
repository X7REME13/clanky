package com.localai.baritoneai.game.skills;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** La parte pura de las habilidades: plazos, metas y condiciones, sin Minecraft. */
public final class SkillLogic {
    private static final Pattern BRACKET_ID = Pattern.compile("\\[([a-z0-9_.-]+:[a-z0-9_./-]+)]");
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private SkillLogic() {}

    public static long huntDeadlineMs(double meters) {
        return 20_000L + Math.round(Math.max(0, meters) * 500.0);
    }

    /** Troncos equivalentes: lo que ya se paso a tablones tambien cuenta. */
    public static int woodUnits(int logs, int planks) {
        return logs + planks / 4;
    }

    /** "Coarse Dirt (3m)" -> coarse_dirt; "Mena [mod:ore]" -> mod:ore. */
    public static String blockQuery(String raw) {
        if (raw == null) return "";
        String q = raw.trim().toLowerCase(Locale.ROOT);
        Matcher m = BRACKET_ID.matcher(q);
        if (m.find()) return m.group(1);
        q = q.replaceAll("\\s*(?:\\(\\d+m\\)|x\\d+)\\s*$", "").replaceAll("[\"'`]", "").trim();
        return q.replaceAll("\\s+", "_");
    }

    /** Unidades ganadas: solo suma lo que aumento (comer o poner bloques no resta). */
    public static <K> int gained(Map<K, Integer> before, Map<K, Integer> now) {
        int total = 0;
        for (Map.Entry<K, Integer> e : now.entrySet()) {
            total += Math.max(0, e.getValue() - before.getOrDefault(e.getKey(), 0));
        }
        return total;
    }

    /** Hora en la que ya se puede salir del refugio. */
    public static boolean isSafeDaytime(long timeOfDay) {
        long tod = Math.floorMod(timeOfDay, 24_000L);
        return tod >= 23_500L || tod < 11_500L;
    }

    public enum BedOutcome { SLEPT, OTHERS_AWAKE, TOUCHED }

    /** Lee el resumen que devuelve WorldInteractor al terminar con una cama. */
    public static BedOutcome bedOutcome(String summary) {
        if (summary != null && summary.startsWith("Dormi en")) return BedOutcome.SLEPT;
        if (summary != null && summary.startsWith("Descanse en")) return BedOutcome.OTHERS_AWAKE;
        return BedOutcome.TOUCHED;
    }

    /** Lo que hace falta saber de cada bloque para elegir donde cavar el refugio. */
    public interface Cells {
        /** Sin colision ni liquido: se puede estar ahi. */
        boolean free(int x, int y, int z);
        boolean dry(int x, int y, int z);
        /** Arena, grava... */
        boolean falls(int x, int y, int z);
        /** Solido, sin liquido, que no cae ni abre pantallas. */
        boolean wall(int x, int y, int z);
        /** Pared que ademas se puede romper con lo que hay. */
        boolean diggable(int x, int y, int z);
    }

    /** true si desde los pies en (x,y,z) se puede cavar 3 hacia abajo sin abrir a cuevas, agua ni lava. */
    public static boolean shelterColumnOk(Cells c, int x, int y, int z) {
        if (!c.free(x, y, z) || !c.free(x, y + 1, z) || c.falls(x, y + 2, z)) return false;
        for (int[] s : SIDES) {
            if (!c.dry(x + s[0], y, z + s[1]) || !c.dry(x + s[0], y + 1, z + s[1])) return false;
        }
        for (int depth = 1; depth <= 3; depth++) {
            if (!c.diggable(x, y - depth, z)) return false;
            for (int[] s : SIDES) {
                if (!c.wall(x + s[0], y - depth, z + s[1])) return false;
            }
        }
        return c.wall(x, y - 4, z);
    }

    /** Tiempo acumulado solo mientras la habilidad corre: los huecos (interrupciones) casi no cuentan. */
    public static final class ActiveTimer {
        static final long MAX_STEP_MS = 1000L;
        private long last = -1;
        private long total;

        public long tick(long nowMs) {
            if (last >= 0) total += Math.max(0, Math.min(MAX_STEP_MS, nowMs - last));
            last = nowMs;
            return total;
        }

        public void reset() {
            last = -1;
            total = 0;
        }
    }

    /** Cuanto hace que no pasa nada. */
    public static final class Quiet {
        private long since = -1;

        public long update(long nowMs, boolean busy) {
            if (busy || since < 0) since = nowMs;
            return nowMs - since;
        }

        public void reset() {
            since = -1;
        }
    }
}
