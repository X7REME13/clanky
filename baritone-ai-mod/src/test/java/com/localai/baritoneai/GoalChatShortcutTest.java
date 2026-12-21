package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GoalChatShortcutTest {

    private static String main(String msg) {
        return BaritoneAiClient.extractGoalCommand(msg, "clanky", "ClankyBot", BaritoneAiClient.MAIN_GOAL_KEYWORDS);
    }

    private static String shortGoal(String msg) {
        return BaritoneAiClient.extractGoalCommand(msg, "clanky", "ClankyBot", BaritoneAiClient.SHORT_GOAL_KEYWORDS);
    }

    private static String mediumGoal(String msg) {
        return BaritoneAiClient.extractGoalCommand(msg, "clanky", "ClankyBot", BaritoneAiClient.MEDIUM_GOAL_KEYWORDS);
    }

    @Test
    void questionsAboutGoalsDoNotOverwriteThem() {
        assertNull(main("clanky cual es tu objetivo ahora"));
        assertNull(main("clanky que objetivo tenes hoy?"));
        assertNull(main("clanky, tu objetivo: cual es?"));
        assertNull(shortGoal("clanky que tenes a corto plazo hoy"));
        assertNull(mediumGoal("clanky como va lo de mediano plazo"));
        assertNull(main("objetivo: llegar al nether"), "Sin mencion al bot no es un atajo");
    }

    @Test
    void explicitGoalCommandsStillWork() {
        assertEquals("llegar al nether", main("clanky objetivo: llegar al nether"));
        assertEquals("llegar al nether", main("ClankyBot, objetivo general: llegar al nether"));
        assertEquals("juntar hierro", main("che clanky objetivo: es juntar hierro"));
        assertEquals("reset", main("clanky objetivo: reset"));
        assertEquals("talar 20 troncos", shortGoal("clanky corto plazo: talar 20 troncos"));
        assertEquals("talar 20 troncos", shortGoal("clanky objetivo corto: talar 20 troncos"));
        assertEquals("clear", mediumGoal("ClankyBot mediano plazo: clear"));
        assertEquals("casa de piedra", mediumGoal("clanky objetivo a mediano plazo: casa de piedra"));
    }

    @Test
    void goalKindsDoNotCrossMatch() {
        assertNull(main("clanky objetivo corto: talar"), "Un objetivo corto no debe pisar el general");
        assertNull(main("clanky objetivo mediano: casa"), "Un objetivo mediano no debe pisar el general");
        assertNull(shortGoal("clanky objetivo: llegar al nether"));
    }
}
