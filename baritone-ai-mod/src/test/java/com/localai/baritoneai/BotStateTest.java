package com.localai.baritoneai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BotStateTest {

    @TempDir
    Path dir;

    @Test
    void configJsonNoLongerContainsHome() {
        AiConfig cfg = new AiConfig();
        cfg.hasHome = true;
        cfg.homeX = 1079;
        String json = cfg.toConfigJson();
        assertFalse(json.contains("homeX"), json);
        assertFalse(json.contains("hasHome"), json);
        assertTrue(json.contains("mainGoal"), "El resto de la config se sigue guardando");
    }

    @Test
    void migratesHomeFromOldConfigOnce() throws Exception {
        AiConfig cfg = new AiConfig();
        cfg.hasHome = true;
        cfg.homeX = 1079;
        cfg.homeY = 63;
        cfg.homeZ = 10;
        Path state = dir.resolve("clanky_state.json");

        BotState migrated = BotState.loadOrMigrate(state, cfg);
        assertTrue(Files.exists(state), "Crea el archivo de estado la primera vez");
        assertEquals(1079, migrated.homeX);

        // La segunda vez manda el archivo de estado, no la config vieja
        AiConfig other = new AiConfig();
        other.homeX = 5;
        BotState loaded = BotState.loadOrMigrate(state, other);
        loaded.applyTo(other);
        assertTrue(other.hasHome);
        assertEquals(1079, other.homeX);
        assertEquals(10, other.homeZ);
    }

    @Test
    void atomicWriteReplacesWithoutLeavingTemp() throws Exception {
        Path f = dir.resolve("x.json");
        AtomicFiles.writeString(f, "{\"a\":1}");
        AtomicFiles.writeString(f, "{\"a\":2}");
        assertEquals("{\"a\":2}", Files.readString(f));
        assertFalse(Files.exists(dir.resolve("x.json.tmp")));
    }
}
