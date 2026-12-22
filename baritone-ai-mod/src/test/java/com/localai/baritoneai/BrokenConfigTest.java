package com.localai.baritoneai;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BrokenConfigTest {
    private static final String BROKEN = "{\"targetX\": 77, \"chatControllers\": [\"Ana\"], ";

    @TempDir
    Path dir;
    private Path file;

    @BeforeEach
    void path() {
        file = dir.resolve("clanky_ai_config.json");
    }

    @Test
    void unaConfigRotaNoSePisaYSeUsaLaUltimaBuena() throws Exception {
        Files.writeString(file, "{\"targetX\": 50, \"customSystemPrompt\": \"soy Clanky\", \"chatControllers\": [\"Ana\"]}");
        AiConfig.loadFrom(file, true);
        Files.writeString(file, BROKEN);

        AiConfig cfg = AiConfig.loadFrom(file, true);
        assertEquals(50, cfg.targetX);
        assertEquals("soy Clanky", cfg.customSystemPrompt);
        assertEquals(List.of("Ana"), cfg.chatControllers);
        assertTrue(cfg.autonomousLife);
        assertEquals(BROKEN, Files.readString(file), "el archivo queda como estaba, para corregirlo");
        assertEquals(50, AiConfig.loadFrom(file, true).targetX, "la copia sirve mas de una vez");
    }

    @Test
    void rotaYSinCopiaArrancaQuieto() throws Exception {
        for (String bad : List.of(BROKEN, "", "{\"targetX\": \"hola\"}")) {
            Files.writeString(file, bad);
            AiConfig cfg = AiConfig.loadFrom(file, true);
            assertFalse(cfg.autonomousLife, bad);
            assertTrue(cfg.provisional);
            assertEquals(bad, Files.readString(file));
            assertFalse(Files.exists(AiConfig.backupOf(file)), "los valores por defecto no son una copia buena");
        }
    }

    @Test
    void siNoExisteSeCreaYSiEstaBienSeCompleta() throws Exception {
        assertTrue(AiConfig.loadFrom(file, true).autonomousLife);
        assertTrue(Files.readString(file).contains("targetX"));
        assertFalse(Files.readString(file).contains("provisional"));
        Files.writeString(file, "{\"targetX\": 5}");
        assertEquals(5, AiConfig.loadFrom(file, true).targetX);
        assertTrue(Files.readString(file).contains("openChests"), "agrega las opciones que faltan");
    }

    @Test
    void laCopiaSigueALosCambiosEnVivo() throws Exception {
        Files.writeString(file, "{\"targetX\": 1}");
        AiConfig.loadFrom(file, true);
        Files.writeString(file, "{\"targetX\": 2}");
        AiConfig.loadQuietOrNull(file).keepBackup(file);
        Files.writeString(file, BROKEN);
        assertEquals(2, AiConfig.loadFrom(file, true).targetX);
    }
}
