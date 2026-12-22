package com.localai.baritoneai.core;

import java.util.List;

/**
 * Foto del mundo en un tick. La llena game.WorldReader (o un test) y despues nadie la modifica.
 * Es lo unico que ven las reglas, la seguridad y el modelo.
 */
public class WorldState {
    public long nowMs;
    public boolean alive = true;
    public double x;
    public double y = 70;
    public double z;
    public float hp = 20f;
    public boolean recentlyHurt;
    public int food = 20;
    public int foodItems;
    /** -1 = no tiene; 0 madera; 1 piedra; 2 hierro... */
    public int pickTier = -1;
    public int swordTier = -1;
    public boolean shield;
    public int armor;
    /** Bloques para tapar o apilar (tierra, piedra, tablones). */
    public int blocks;
    public int logs;
    public boolean bedItem;
    /** Tiene materiales para fabricar algo que le hace falta. */
    public boolean craftable;
    public long timeOfDay = 1000;
    public long day;
    public String biome = "";
    /** El server dejaria dormir ahora (noche o tormenta). */
    public boolean canSleep;
    public boolean overworld = true;
    public boolean sky = true;
    public boolean inLava;
    public boolean lowAir;
    public boolean sleeping;
    public List<Threat> threats = List.of();
    public List<Animal> animals = List.of();
    /** Jugadores a la vista, en minusculas. */
    public List<String> players = List.of();
    /** Cama segura mas cercana (hasta 48 bloques) o null. */
    public Pos bed;
    /** Cofre normal a la vista, todavia sin abrir, o null. Nunca uno trampa. */
    public Pos chest;
    /** Llueve en este lugar: los mobs no se queman con el sol. */
    public boolean rain;
    /** Tormenta electrica: aparecen mobs tambien de dia. */
    public boolean thunder;
    /** Comida cruda que se puede cocinar. */
    public int rawFood;
    /** Tiene (o puede fabricar) horno. */
    public boolean canFurnace;
    /** Tiene algo para quemar. */
    public boolean fuel;
    /** Primer bloque de un gran cuerpo de agua que corta el camino al destino, o null. */
    public Pos waterAhead;
    /** Tiene un barco o madera para fabricarlo. */
    public boolean canBoat;
    /** Madera total, en troncos. */
    public int wood;
    public boolean riding;
    /** Lugares vacios del inventario. */
    public int freeSlots = 20;
    /** Id del tronco mas cercano o null. */
    public String nearLog;
    /** Hay piedra a la vista cerca de la superficie. */
    public boolean stoneNear;

    public boolean badWeather() {
        return rain || thunder;
    }

    public double distTo(double tx, double tz) {
        return Math.hypot(tx - x, tz - z);
    }

    public boolean threatWithin(double r) {
        for (Threat t : threats) if (t.dist() <= r) return true;
        return false;
    }

    public int bx() { return (int) Math.floor(x); }
    public int by() { return (int) Math.floor(y); }
    public int bz() { return (int) Math.floor(z); }
}
