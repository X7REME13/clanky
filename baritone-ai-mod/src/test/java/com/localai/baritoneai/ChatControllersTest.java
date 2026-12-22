package com.localai.baritoneai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ChatControllersTest {

    @Test
    void emptyListMeansNobodyControlsTheBot() {
        AiConfig cfg = new AiConfig();
        cfg.sanitize();
        assertTrue(cfg.chatControllers.isEmpty());
        assertFalse(cfg.isChatController("Steve"));
        assertFalse(cfg.isChatController(""));
        assertFalse(cfg.isChatController(null));
    }

    @Test
    void onlyListedPlayersAreControllersCaseInsensitive() {
        AiConfig cfg = new AiConfig();
        cfg.chatControllers = new ArrayList<>(Arrays.asList(" X7REME13 ", "Jorsutta", "", null));
        cfg.sanitize();
        assertEquals(Arrays.asList("X7REME13", "Jorsutta"), cfg.chatControllers, "sanitize limpia vacios, nulls y espacios");
        assertTrue(cfg.isChatController("x7reme13"));
        assertTrue(cfg.isChatController("Jorsutta"));
        assertFalse(cfg.isChatController("Griefer123"));
    }

    @Test
    void missingOrNullFieldInJsonLoadsAsEmptyList(@TempDir Path tmp) throws Exception {
        Path oldCfg = tmp.resolve("old.json");
        Files.writeString(oldCfg, "{\"triggerWord\": \"clanky\"}", StandardCharsets.UTF_8);
        AiConfig loaded = AiConfig.loadQuietOrNull(oldCfg);
        assertNotNull(loaded);
        assertNotNull(loaded.chatControllers);
        assertTrue(loaded.chatControllers.isEmpty());

        Path nullCfg = tmp.resolve("null.json");
        Files.writeString(nullCfg, "{\"chatControllers\": null}", StandardCharsets.UTF_8);
        AiConfig loadedNull = AiConfig.loadQuietOrNull(nullCfg);
        assertNotNull(loadedNull);
        assertNotNull(loadedNull.chatControllers);
        assertFalse(loadedNull.isChatController("Steve"));
    }

    @Test
    void asteriscoEsCualquieraPeroNoSinNombre() {
        AiConfig cfg = new AiConfig();
        cfg.chatControllers = new ArrayList<>(Arrays.asList("*"));
        cfg.sanitize();
        assertTrue(cfg.isChatController("Quien_Sea"));
        assertFalse(cfg.isChatController(""));
    }
}
