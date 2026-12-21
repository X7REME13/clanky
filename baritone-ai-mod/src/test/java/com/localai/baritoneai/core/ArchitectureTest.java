package com.localai.baritoneai.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** El nucleo se prueba sin Minecraft y el modelo no toca el movimiento. */
class ArchitectureTest {
    private static final Path ROOT = Path.of("src/main/java/com/localai/baritoneai");

    private static List<String> offenders(String dir, String... forbidden) throws IOException {
        List<String> out = new ArrayList<>();
        Path p = ROOT.resolve(dir);
        if (!Files.isDirectory(p)) return out;
        try (Stream<Path> files = Files.walk(p)) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                String src = Files.readString(f, StandardCharsets.UTF_8);
                for (String bad : forbidden) {
                    if (src.contains(bad)) out.add(f.getFileName() + " usa " + bad);
                }
            }
        }
        return out;
    }

    @Test
    void coreNoDependeDeMinecraftNiDeBaritone() throws IOException {
        assertTrue(Files.isDirectory(ROOT.resolve("core")), "no encuentro " + ROOT.toAbsolutePath());
        assertEquals(List.of(), offenders("core",
                "import net.minecraft", "import static net.minecraft",
                "import com.localai.baritoneai.BaritoneBridge"));
    }

    @Test
    void elModeloNoUsaBaritone() throws IOException {
        assertEquals(List.of(), offenders("llm", "BaritoneBridge"));
    }
}
