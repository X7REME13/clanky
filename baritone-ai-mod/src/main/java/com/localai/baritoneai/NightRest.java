package com.localai.baritoneai;

/** Reglas puras de cuando y por que dormir (sin Minecraft, para poder testearlas). */
public final class NightRest {
    private NightRest() {}

    /** Primer tick en que vanilla deja dormir con cielo despejado / con lluvia. */
    static final long SLEEP_START_CLEAR = 12542L;
    static final long SLEEP_END_CLEAR = 23459L;
    static final long SLEEP_START_RAIN = 12010L;
    static final long SLEEP_END_RAIN = 23991L;

    /** Igual que vanilla: de noche se puede dormir; con tormenta, siempre. */
    public static boolean canSleepNow(long timeOfDay, boolean raining, boolean thundering) {
        if (thundering) return true;
        long tod = Math.floorMod(timeOfDay, 24000L);
        return raining
                ? (tod >= SLEEP_START_RAIN && tod <= SLEEP_END_RAIN)
                : (tod >= SLEEP_START_CLEAR && tod <= SLEEP_END_CLEAR);
    }

    /** Motivo legible de los mensajes vanilla "block.minecraft.bed.*"; null si no es uno de esos. */
    public static String bedRefusalReason(String translationKey) {
        if (translationKey == null) return null;
        return switch (translationKey) {
            case "block.minecraft.bed.no_sleep" -> "solo se puede dormir de noche o con tormenta";
            case "block.minecraft.bed.not_safe" -> "hay monstruos cerca de la cama";
            case "block.minecraft.bed.occupied" -> "la cama esta ocupada";
            case "block.minecraft.bed.too_far_away" -> "la cama quedo muy lejos";
            case "block.minecraft.bed.obstructed" -> "la cama esta obstruida";
            case "block.minecraft.bed.not_valid" -> "la cama ya no sirve (rota o falta un bloque)";
            default -> null;
        };
    }

    /**
     * Linea para la telemetria del LLM. bedLabel null = no hay cama segura cerca.
     * lastRefusal: motivo de la ultima cama rechazada (reciente) o null.
     */
    public static String promptLine(boolean canSleep, boolean bedsWork, String bedLabel, int bedDist, String lastRefusal,
                                    boolean hasBedItem) {
        if (!bedsWork) {
            return "- Dormir: en esta dimension las camas EXPLOTAN; nunca uses 'sleep' aca.\n";
        }
        StringBuilder sb = new StringBuilder("- Dormir: ");
        if (canSleep) {
            sb.append("ES DE NOCHE, SE PUEDE DORMIR. ");
            if (bedLabel != null) {
                sb.append("Cama mas cercana: ").append(bedLabel).append(" a ").append(bedDist)
                        .append("m -> PRIORIDAD: usa action 'sleep' antes que seguir el waypoint.");
            } else if (hasBedItem) {
                sb.append("No hay camas cerca pero TENES UNA CAMA en el inventario: usa action 'sleep' y se coloca sola al lado tuyo.");
            } else {
                sb.append("No hay camas seguras a 48 bloques: no viajes de noche; refugiate (tapate con bloques) "
                        + "o busca una aldea. Con 3 de lana se craftea una cama sola.");
            }
        } else {
            sb.append(bedLabel != null
                    ? "todavia es de dia; cama mas cercana: " + bedLabel + " a " + bedDist + "m."
                    : "todavia es de dia; no hay camas cerca.");
        }
        if (lastRefusal != null && !lastRefusal.isBlank()) {
            sb.append(" Ultimo intento de dormir fallo: ").append(lastRefusal).append(".");
        }
        return sb.append("\n").toString();
    }
}
