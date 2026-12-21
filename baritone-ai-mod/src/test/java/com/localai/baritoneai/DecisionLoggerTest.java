package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

class DecisionLoggerTest {

    @Test
    void lineFormatIsUnchanged() {
        // El formato tiene que seguir igual: lo leen los analisis del log y scripts/juntar-logs.sh
        assertEquals("[16:44:09] [CRAFTEO] stick (Stick)",
                DecisionLogger.formatLine(LocalTime.of(16, 44, 9), "crafteo", " stick (Stick)\n"));
        assertEquals("[00:00:00] [INFO] a b", DecisionLogger.formatLine(LocalTime.MIDNIGHT, "", "a\r\nb"));
    }
}
