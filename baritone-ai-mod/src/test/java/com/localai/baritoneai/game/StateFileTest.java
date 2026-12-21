package com.localai.baritoneai.game;

import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Pos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class StateFileTest {
    @Test
    void loAprendidoSobreviveAUnReinicio(@TempDir Path dir) {
        Path file = dir.resolve("clanky_state.json");
        Memory.Persistent p = new Memory.Persistent();
        p.targetX = 10;
        p.targetZ = -20;
        p.grave = new Pos(1, 64, 2);
        p.dangers.add(new Memory.Danger(5, 6, "creeper"));
        Memory.RouteStats st = new Memory.RouteStats();
        st.attempts = 2;
        p.routes.put("directo", st);
        new StateFile(file).save(p);

        Memory.Persistent r = new StateFile(file).load();
        assertEquals(10, r.targetX);
        assertEquals(new Pos(1, 64, 2), r.grave);
        assertEquals("creeper", r.dangers.get(0).cause);
        assertEquals(2, r.routes.get("directo").attempts);
    }

    @Test
    void elEstadoDeLaV1ODaniadoNoRompe(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("clanky_state.json");
        Files.writeString(file, "{\"hasHome\":true,\"homeX\":1,\"homeY\":64,\"homeZ\":2}");
        assertTrue(new StateFile(file).load().dangers.isEmpty());
        Files.writeString(file, "{\"targetX\":5, ");
        assertNull(new StateFile(file).load().targetX);
    }
}
