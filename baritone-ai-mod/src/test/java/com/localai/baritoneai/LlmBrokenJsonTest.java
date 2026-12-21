package com.localai.baritoneai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LlmBrokenJsonTest {

    @Test
    void truncatedJsonNeverBecomesChat() {
        String truncated = "{\"pensamiento\": \"veo un creeper cerca, conviene alejarme\", \"plan\": \"1) alejarme 2) com";
        LlmClient.BotDecision d = LlmClient.parseDecisionJson(truncated);
        assertEquals("", d.chat, "Un JSON cortado no debe salir al chat");
        assertEquals("", d.baritone);
        assertEquals("", d.action);
        assertFalse(d.error.isEmpty(), "Debe marcarse como error para que applyDecision lo descarte");
    }

    @Test
    void malformedJsonAndReasoningLeaksAreErrors() {
        assertFalse(LlmClient.parseDecisionJson("{\"chat\": \"hola\" \"baritone\": }").error.isEmpty());
        assertFalse(LlmClient.parseDecisionJson("\"chat\": \"hola\", \"baritone\": \"explore\"").error.isEmpty());
        LlmClient.BotDecision think = LlmClient.parseDecisionJson("<think>tengo que decidir si exploro o mino");
        assertEquals("", think.chat);
        assertFalse(think.error.isEmpty());
    }

    @Test
    void plainTextReplyStillWorksAsChat() {
        LlmClient.BotDecision d = LlmClient.parseDecisionJson("todo tranqui, recorriendo la zona");
        assertEquals("", d.error);
        assertEquals("todo tranqui, recorriendo la zona", d.chat);
    }

    @Test
    void validJsonIsUnaffected() {
        LlmClient.BotDecision d = LlmClient.parseDecisionJson("{\"subgoal\":\"talar\",\"chat\":\"voy por madera\",\"baritone\":\"mine 6 oak_log\",\"action\":\"\",\"emote\":\"none\"}");
        assertEquals("", d.error);
        assertEquals("voy por madera", d.chat);
        assertEquals("mine 6 oak_log", d.baritone);
    }
}
