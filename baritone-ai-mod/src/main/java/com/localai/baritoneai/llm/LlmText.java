package com.localai.baritoneai.llm;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Locale;

/** Utilidades de texto compartidas por el paquete. */
final class LlmText {
    private LlmText() {}

    /** Una sola linea, sin caracteres de control, cortada a max. */
    static String clip(String s, int max) {
        if (s == null) return "";
        String one = s.replaceAll("[\\p{Cntrl}\\u2028\\u2029]+", " ").trim();
        return one.length() <= max ? one : one.substring(0, max).trim();
    }

    /** El objeto JSON que haya entre la primera { y la ultima }, o null. */
    static JsonObject jsonObject(String raw) {
        if (raw == null) return null;
        String s = raw.replaceAll("(?s)<think>.*?</think>", " ");
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        try {
            return JsonParser.parseString(s.substring(start, end + 1)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    /** Texto que intento ser JSON o razonamiento y no debe salir al chat. */
    static boolean looksLikeBrokenJson(String raw) {
        if (raw == null) return false;
        String s = raw.trim();
        return s.contains("{") || s.contains("}") || s.contains("\":")
                || s.startsWith("```") || s.toLowerCase(Locale.ROOT).contains("<think>");
    }

    static String timeWords(long timeOfDay) {
        long t = Math.floorMod(timeOfDay, 24_000L);
        if (t >= 23_300 || t < 1_000) return "amanecer";
        if (t < 5_000) return "mañana";
        if (t < 7_000) return "mediodia";
        if (t < 11_800) return "tarde";
        if (t < 12_300) return "atardecer, ya casi es de noche";
        return "noche";
    }
}
