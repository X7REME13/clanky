package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClankyLogTest {

    @Test
    void hidesAuthPasswords() {
        assertEquals("/login ***", ClankyLog.redact("/login MiClave123"));
        assertEquals("enviando register *** al server", ClankyLog.redact("enviando register abc abc al server"));
        assertFalse(ClankyLog.redact("sendChatCommand login s3cr3t").contains("s3cr3t"));
        assertEquals("voy a minar madera", ClankyLog.redact("voy a minar madera"));
    }

    @Test
    void stripsOldPrefixAndClipsLongText() {
        assertEquals("Chat saliente -> hola", ClankyLog.stripPrefix("[BaritoneAI] Chat saliente -> hola"));
        assertEquals("abc...(+3c)", ClankyLog.clip("abcdef", 3));
        assertEquals("a b", ClankyLog.clip("a\nb", 10));
    }

    @Test
    void callerNamesTheCallingMethod() {
        assertTrue(ClankyLog.caller().startsWith("ClankyLogTest.callerNamesTheCallingMethod"), ClankyLog.caller());
    }
}
