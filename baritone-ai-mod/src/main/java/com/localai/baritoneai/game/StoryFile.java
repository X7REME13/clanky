package com.localai.baritoneai.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.localai.baritoneai.AtomicFiles;
import com.localai.baritoneai.ClankyLog;
import com.localai.baritoneai.core.Story;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** clanky_story.json: recuerdos y lore. Se puede leer y editar a mano con el bot apagado. */
public final class StoryFile {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Path path;
    private String lastWritten = "";

    public StoryFile(Path path) {
        this.path = path;
    }

    public Story.Data load() {
        if (!Files.exists(path)) return new Story.Data();
        try {
            Story.Data d = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Story.Data.class);
            if (d == null) return new Story.Data();
            if (d.memories == null) d.memories = new ArrayList<>();
            if (d.lore == null) d.lore = new ArrayList<>();
            if (d.people == null) d.people = new LinkedHashMap<>();
            if (d.biomes == null) d.biomes = new ArrayList<>();
            d.memories.removeIf(e -> e == null || e.fact == null);
            d.memories.forEach(e -> {
                if (e.when == null) e.when = "";
                if (e.tale == null) e.tale = "";
            });
            d.lore.removeIf(l -> l == null || l.isBlank());
            return d;
        } catch (Exception e) {
            // Una historia larga no se pisa por una coma mal puesta: se guarda aparte
            Path backup = path.resolveSibling(path.getFileName() + ".roto");
            try {
                Files.move(path, backup, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ignored) {
            }
            ClankyLog.warn("HISTORIA", "No pude leer " + path + "; la dejo en " + backup + " y empiezo otra", e);
            return new Story.Data();
        }
    }

    /** Escribe solo si algo cambio. */
    public void save(Story.Data d) {
        String json = GSON.toJson(d);
        if (json.equals(lastWritten)) return;
        try {
            AtomicFiles.writeString(path, json);
            lastWritten = json;
        } catch (Exception e) {
            ClankyLog.warnRateLimited("story-save", 60000L, "HISTORIA", "No pude guardar " + path, e);
        }
    }
}
