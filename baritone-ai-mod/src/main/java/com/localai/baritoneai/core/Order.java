package com.localai.baritoneai.core;

/** Una orden concreta para el cuerpo. Las reglas y el modelo usan las mismas. */
public record Order(Type type, int x, int z, String arg) {
    public enum Type {
        VIAJAR("ir a x z por la superficie"),
        VIAJAR_ROMPIENDO("ir a x z pudiendo romper bloques para abrirse paso"),
        CAZAR("cazar un animal cercano para comer (bloque = id del animal, opcional)"),
        COFRE("abrir el cofre seguro cercano y sacar lo que sirva"),
        COCINAR("cocinar la comida cruda en un horno"),
        BARCO("cruzar en barco el agua que hay adelante"),
        MADERA("talar troncos"),
        PIEDRA("picar piedra"),
        MINAR("picar el bloque con ese id"),
        CRAFTEAR("fabricar las herramientas que falten"),
        DORMIR("dormir en la cama cercana o en la propia"),
        MARCAR_CAMA("tocar la cama cercana para reaparecer ahi"),
        REFUGIO("cavar, taparse y esperar a que amanezca o pase el peligro"),
        TUMBA("recuperar las cosas de la tumba"),
        ACOMPANAR("seguir de cerca al jugador con ese nombre"),
        SUBIR("salir a la superficie"),
        ESPERAR("quedarse quieto x segundos");

        public final String help;

        Type(String help) {
            this.help = help;
        }
    }

    public static Order of(Type t) {
        return new Order(t, 0, 0, "");
    }

    public static Order travel(int x, int z, String route) {
        return new Order(Type.VIAJAR, x, z, route);
    }

    public static Order waitSeconds(int s) {
        return new Order(Type.ESPERAR, s, 0, "");
    }

    public boolean isTravel() {
        return type == Type.VIAJAR || type == Type.VIAJAR_ROMPIENDO;
    }

    @Override
    public String toString() {
        return switch (type) {
            case VIAJAR, VIAJAR_ROMPIENDO -> type + " " + x + " " + z + (arg.isEmpty() ? "" : " (" + arg + ")");
            case ESPERAR -> type + " " + x + "s";
            default -> arg.isEmpty() ? type.name() : type + " " + arg;
        };
    }
}
