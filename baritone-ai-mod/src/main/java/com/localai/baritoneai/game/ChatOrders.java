package com.localai.baritoneai.game;

import com.localai.baritoneai.core.Order;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parser puro de ordenes por chat. Recibe el texto sin el nombre del bot y devuelve la orden
 * solo si la frase completa coincide (nada de "para que sirve esto" ni "estado del server").
 */
public final class ChatOrders {
    private static final int MAX_ABS_COORD = 30000000;
    private static final Pattern INT_TOKEN = Pattern.compile("-?\\d+");
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}\\s.-]");
    /** Puntos sueltos (fin de frase) se van; los decimales "10.5" quedan y hacen fallar el parseo. */
    private static final Pattern LOOSE_DOT = Pattern.compile("(?<!\\d)\\.|\\.(?!\\d)");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    /** SEGUIR = seguir con lo suyo; ACOMPANAR = ir atras del que habla; TAREA = una accion concreta. */
    public enum Kind { IR, VENIR, ACOMPANAR, CAMPAMENTO, PARAR, SEGUIR, ESTADO, TUMBA, TAREA }

    public record Command(Kind kind, int x, int z, Order.Type task) {
        public Command(Kind kind, int x, int z) {
            this(kind, x, z, null);
        }
    }

    private static final Map<Order.Type, Set<String>> TASKS = Map.of(
            Order.Type.MADERA, Set.of("tala", "talar", "anda a talar", "junta madera", "busca madera"),
            Order.Type.PIEDRA, Set.of("pica piedra", "junta piedra", "busca piedra"),
            Order.Type.CAZAR, Set.of("caza", "cazar", "anda a cazar", "busca comida"),
            Order.Type.COCINAR, Set.of("cocina", "cocinar", "cocina la comida"),
            Order.Type.CRAFTEAR, Set.of("craftea", "fabrica herramientas", "hace herramientas"),
            Order.Type.DORMIR, Set.of("dormi", "duerme", "anda a dormir"),
            Order.Type.REFUGIO, Set.of("refugiate", "refugio", "hace un refugio"),
            Order.Type.COFRE, Set.of("abri el cofre", "abre el cofre", "revisa el cofre"),
            Order.Type.BARCO, Set.of("usa el barco", "cruza en barco"),
            Order.Type.SUBIR, Set.of("subi", "sube", "sali a la superficie"));

    private ChatOrders() {}

    /** Devuelve la orden o null si el texto no es una orden completa. */
    public static Command parse(String text) {
        if (text == null) return null;
        String norm = normalize(text);
        if (norm.isEmpty()) return null;

        Command goTo = parseGoTo(norm.split(" "));
        if (goTo != null) return goTo;

        switch (norm) {
            case "para", "quieto", "stop", "frena" -> {
                return new Command(Kind.PARAR, 0, 0);
            }
            case "segui", "continua", "dale segui" -> {
                return new Command(Kind.SEGUIR, 0, 0);
            }
            case "estado", "status" -> {
                return new Command(Kind.ESTADO, 0, 0);
            }
            case "tumba", "busca tu tumba" -> {
                return new Command(Kind.TUMBA, 0, 0);
            }
            case "veni", "ven", "veni aca", "ven aqui", "veni conmigo" -> {
                return new Command(Kind.VENIR, 0, 0);
            }
            case "seguime", "sigueme", "acompaname" -> {
                return new Command(Kind.ACOMPANAR, 0, 0);
            }
            case "campamento", "volve al campamento", "anda al campamento", "ve al campamento" -> {
                return new Command(Kind.CAMPAMENTO, 0, 0);
            }
            default -> {
                for (Map.Entry<Order.Type, Set<String>> e : TASKS.entrySet()) {
                    if (e.getValue().contains(norm)) return new Command(Kind.TAREA, 0, 0, e.getKey());
                }
                return null;
            }
        }
    }

    /** "ve a X Z", "anda a X Z", "ir a X Z", "goto X Z" (o con 3 numeros: se ignora el Y). */
    private static Command parseGoTo(String[] tokens) {
        int start;
        if (tokens.length >= 2 && tokens[0].equals("ve") && tokens[1].equals("a")) {
            start = 2;
        } else if (tokens.length >= 2 && tokens[0].equals("anda") && tokens[1].equals("a")) {
            start = 2;
        } else if (tokens.length >= 2 && tokens[0].equals("ir") && tokens[1].equals("a")) {
            start = 2;
        } else if (tokens.length >= 1 && tokens[0].equals("goto")) {
            start = 1;
        } else {
            return null;
        }

        int count = tokens.length - start;
        if (count != 2 && count != 3) return null;

        List<Integer> nums = new ArrayList<>(count);
        for (int i = start; i < tokens.length; i++) {
            if (!INT_TOKEN.matcher(tokens[i]).matches()) return null;
            int value;
            try {
                value = Integer.parseInt(tokens[i]);
            } catch (NumberFormatException e) {
                return null;
            }
            if (value > MAX_ABS_COORD || value < -MAX_ABS_COORD) return null;
            nums.add(value);
        }

        int x = nums.get(0);
        int z = (count == 3) ? nums.get(2) : nums.get(1);
        return new Command(Kind.IR, x, z);
    }

    /**
     * Minusculas, sin tildes, signos reemplazados por espacios y espacios colapsados.
     * El guion se conserva para los numeros negativos.
     */
    static String normalize(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        String noMarks = MARKS.matcher(decomposed).replaceAll("");
        String lower = noMarks.toLowerCase(Locale.ROOT);
        String cleaned = LOOSE_DOT.matcher(NON_WORD.matcher(lower).replaceAll(" ")).replaceAll(" ");
        return cleaned.trim().replaceAll("\\s+", " ");
    }
}
