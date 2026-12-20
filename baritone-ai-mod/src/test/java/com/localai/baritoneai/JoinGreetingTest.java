package com.localai.baritoneai;

import net.minecraft.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JoinGreetingTest {

    @Test
    void detectsVanillaJoinMessageRegardlessOfLanguage() {
        Text join = Text.translatable("multiplayer.player.joined", Text.literal("Steve"));
        assertEquals("Steve", BaritoneAiClient.extractJoinedPlayer(join));

        Text renamed = Text.translatable("multiplayer.player.joined.renamed", Text.literal("Alex"), Text.literal("AlexViejo"));
        assertEquals("Alex", BaritoneAiClient.extractJoinedPlayer(renamed));
    }

    @Test
    void detectsPlainTextJoinMessagesInEnglishAndSpanish() {
        assertEquals("Steve", BaritoneAiClient.extractJoinedPlayer("Steve joined the game"));
        assertEquals("X7REME13", BaritoneAiClient.extractJoinedPlayer("§eX7REME13 joined the game"));
        assertEquals("Jorsutta", BaritoneAiClient.extractJoinedPlayer("Jorsutta se ha unido a la partida"));
        assertEquals("Jorsutta", BaritoneAiClient.extractJoinedPlayer("Jorsutta se unió a la partida"));
    }

    @Test
    void ignoresOtherMessages() {
        assertNull(BaritoneAiClient.extractJoinedPlayer("Steve left the game"));
        assertNull(BaritoneAiClient.extractJoinedPlayer("<Steve> alguien joined the game"));
        assertNull(BaritoneAiClient.extractJoinedPlayer(Text.translatable("multiplayer.player.left", Text.literal("Steve"))));
        assertNull(BaritoneAiClient.extractJoinedPlayer(Text.literal("ClankyBot has made the advancement [Stone Age]")));
        assertNull(BaritoneAiClient.extractJoinedPlayer((String) null));
    }

    @Test
    void greetingConfigDefaultsAndLimits(@TempDir Path tmp) throws Exception {
        AiConfig cfg = new AiConfig();
        cfg.sanitize();
        assertEquals("Shallom", cfg.joinGreeting);
        assertEquals(10, cfg.joinGreetingDelaySeconds);

        Path old = tmp.resolve("old.json");
        Files.writeString(old, "{\"triggerWord\": \"clanky\"}", StandardCharsets.UTF_8);
        AiConfig loaded = AiConfig.loadQuietOrNull(old);
        assertNotNull(loaded);
        assertEquals("Shallom", loaded.joinGreeting, "Una config vieja sin el campo usa el saludo por defecto");

        AiConfig off = new AiConfig();
        off.joinGreeting = "  ";
        off.joinGreetingDelaySeconds = -3;
        off.sanitize();
        assertTrue(off.joinGreeting.isBlank(), "Vacio desactiva el saludo");
        assertEquals(0, off.joinGreetingDelaySeconds);
    }
}
