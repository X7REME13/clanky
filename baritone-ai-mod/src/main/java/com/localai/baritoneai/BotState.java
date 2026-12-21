package com.localai.baritoneai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Estado que escribe el bot mientras juega (hoy: la casa). Va en clanky_state.json para que
 * clanky_ai_config.json quede solo para lo que edita el humano y no cambie en cada partida.
 */
public class BotState {
    public static final Path STATE_PATH = Paths.get("/mnt/datos-1tb/local-ai-mc/clanky_state.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public boolean hasHome = false;
    public int homeX = 0;
    public int homeY = 64;
    public int homeZ = 0;

    /** Lee el estado; si no existe, lo crea con la casa que tenia la config (migracion de una sola vez). */
    public static BotState loadOrMigrate(Path path, AiConfig cfg) {
        try {
            if (Files.exists(path)) {
                BotState loaded = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), BotState.class);
                if (loaded != null) return loaded;
            }
        } catch (Exception e) {
            ClankyLog.warn("ESTADO", "No pude leer " + path + "; uso la casa de la config", e);
        }
        BotState migrated = new BotState();
        migrated.copyFrom(cfg);
        migrated.saveTo(path);
        ClankyLog.info("ESTADO", "Creado " + path + " con la casa de la config (hasHome=" + migrated.hasHome
                + " " + migrated.homeX + "," + migrated.homeY + "," + migrated.homeZ + ")");
        return migrated;
    }

    /** Pone el estado en la config en memoria (despues de cargar o recargar la config). */
    public void applyTo(AiConfig cfg) {
        if (cfg == null) return;
        cfg.hasHome = hasHome;
        cfg.homeX = homeX;
        cfg.homeY = homeY;
        cfg.homeZ = homeZ;
    }

    public void copyFrom(AiConfig cfg) {
        if (cfg == null) return;
        hasHome = cfg.hasHome;
        homeX = cfg.homeX;
        homeY = cfg.homeY;
        homeZ = cfg.homeZ;
    }

    public void save() {
        saveTo(STATE_PATH);
    }

    public void saveTo(Path path) {
        try {
            AtomicFiles.writeString(path, GSON.toJson(this));
        } catch (Exception e) {
            ClankyLog.warn("ESTADO", "No pude guardar " + path, e);
        }
    }
}
