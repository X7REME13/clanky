package com.localai.baritoneai.game;

import com.localai.baritoneai.core.Story;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class StoryFileTest {
    @Test
    void guardaYLee(@TempDir Path dir) {
        Path f = dir.resolve("clanky_story.json");
        Story s = new Story(new Story.Data());
        s.closeChapter("dia 1", "el faro", "listo");
        s.addLore("Vengo de una isla que ya no existe");
        s.asked("Ana");
        new StoryFile(f).save(s.data());
        Story.Data d = new StoryFile(f).load();
        assertEquals(1, d.chapters);
        assertEquals(s.data().memories.get(0).fact, d.memories.get(0).fact);
        assertEquals(1, d.people.get("Ana"));
    }

    @Test
    void unArchivoRotoNoSePierde(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("clanky_story.json");
        Files.writeString(f, "{\"lore\": [\"algo\", ");
        assertTrue(new StoryFile(f).load().lore.isEmpty());
        assertTrue(Files.readString(dir.resolve("clanky_story.json.roto")).contains("algo"));
    }
}
