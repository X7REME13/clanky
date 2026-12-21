package com.localai.baritoneai.game;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class JoinedPlayerTest {

    @Test
    void detectaIngresosEnInglesYEspanol() {
        assertEquals("Steve", ChatHandler.extractJoinedPlayer("Steve joined the game"));
        assertEquals("Steve", ChatHandler.extractJoinedPlayer("Steve se ha unido a la partida"));
        assertEquals("Steve", ChatHandler.extractJoinedPlayer("Steve se unió a la partida"));
        assertEquals("Steve", ChatHandler.extractJoinedPlayer("Steve se unio a la partida"));
    }

    @Test
    void ignoraColoresYEspacios() {
        assertEquals("Steve", ChatHandler.extractJoinedPlayer("§eSteve joined the game"));
        assertEquals("Steve", ChatHandler.extractJoinedPlayer("  Steve joined the game  "));
    }

    @Test
    void aceptaNombresLimitesYGuiones() {
        assertEquals("Juan_99", ChatHandler.extractJoinedPlayer("Juan_99 joined the game"));
        assertEquals("Ab", ChatHandler.extractJoinedPlayer("Ab joined the game"));
    }

    @Test
    void nullYVacioSonNull() {
        assertNull(ChatHandler.extractJoinedPlayer((String) null));
        assertNull(ChatHandler.extractJoinedPlayer(""));
        assertNull(ChatHandler.extractJoinedPlayer("   "));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Steve left the game",
            "Steve joined the game extra",
            "a joined the game",
            "ThisNameIsWayTooLong1 joined the game",
            "<Steve> joined the game",
            "joined the game",
            "Steve: joined the game",
            "Steve has made the advancement [Hola]"
    })
    void noEsIngreso(String texto) {
        assertNull(ChatHandler.extractJoinedPlayer(texto));
    }
}
