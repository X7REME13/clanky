package com.localai.baritoneai.game;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.localai.baritoneai.AtomicFiles;
import com.localai.baritoneai.ClankyLog;
import com.localai.baritoneai.core.Memory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** clanky_state.json: lo que el bot aprende y no puede perder si se reinicia. */
public final class StateFile {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path path;
    private String lastWritten = "";

    public StateFile(Path path) {
        this.path = path;
    }

    public Memory.Persistent load() {
        try {
            if (Files.exists(path)) {
                Memory.Persistent p = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Memory.Persistent.class);
                if (p != null) {
                    if (p.dangers == null) p.dangers = new java.util.ArrayList<>();
                    if (p.chests == null) p.chests = new java.util.ArrayList<>();
                    if (p.routes == null) p.routes = new java.util.LinkedHashMap<>();
                    if (p.checkpointX == null || p.checkpointZ == null) p.checkpointX = p.checkpointZ = null;
                    if (p.targetX == null || p.targetZ == null) p.targetX = p.targetZ = null;
                    return p;
                }
            }
        } catch (Exception e) {
            ClankyLog.warn("ESTADO", "No pude leer " + path + "; empiezo de cero", e);
        }
        return new Memory.Persistent();
    }

    /** Escribe solo si algo cambio. */
    public void save(Memory.Persistent p) {
        String json = GSON.toJson(p);
        if (json.equals(lastWritten)) return;
        try {
            AtomicFiles.writeString(path, json);
            lastWritten = json;
        } catch (Exception e) {
            ClankyLog.warnRateLimited("state-save", 60000L, "ESTADO", "No pude guardar " + path, e);
        }
    }
}
