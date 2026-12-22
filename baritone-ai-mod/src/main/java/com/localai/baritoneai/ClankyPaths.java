package com.localai.baritoneai;

import java.nio.file.Path;
import java.nio.file.Paths;

/** Carpeta de datos del bot. Se cambia con -Dclanky.dir=/otra/carpeta. */
public final class ClankyPaths {
    public static final Path DIR = Paths.get(System.getProperty("clanky.dir", "/mnt/datos-1tb/local-ai-mc"));

    private ClankyPaths() {}

    public static Path of(String file) {
        return DIR.resolve(file);
    }
}
