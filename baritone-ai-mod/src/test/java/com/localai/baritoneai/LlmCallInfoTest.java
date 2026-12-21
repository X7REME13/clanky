package com.localai.baritoneai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LlmCallInfoTest {

    @Test
    void describesRealModelTokensAndTime() {
        JsonObject root = JsonParser.parseString("{\"model\":\"Qwen3.5-9B-Q4_K_M.gguf\","
                + "\"usage\":{\"prompt_tokens\":3100,\"completion_tokens\":180},"
                + "\"timings\":{\"cache_n\":2400,\"predicted_per_second\":34.56}}").getAsJsonObject();
        String line = LlmClient.describeCall(root, "stop", 0, 6200);
        assertEquals("modelo=Qwen3.5-9B-Q4_K_M.gguf prompt=3100 (cache 2400) resp=180 34.6tok/s 6.2s fin=stop", line);
    }

    @Test
    void toleratesMissingFields() {
        JsonObject root = JsonParser.parseString("{}").getAsJsonObject();
        assertEquals("modelo=? prompt=-1 resp=-1 0.5s fin=?", LlmClient.describeCall(root, "", 0, 500));
    }

    @Test
    void nullContentIsEmptyNotACrash() {
        JsonObject msg = JsonParser.parseString("{\"content\":null,\"reasoning_content\":\"pienso...\"}").getAsJsonObject();
        assertEquals("", LlmClient.stringOrEmpty(msg, "content"));
        assertEquals("pienso...", LlmClient.stringOrEmpty(msg, "reasoning_content"));
    }

    @Test
    void explainsWhenThinkingAteAllTokens() {
        String e = LlmClient.explainFailure("Respuesta vacia", "length", 1500, 768, true);
        assertTrue(e.contains("pensando"), e);
        assertTrue(e.contains("enableThinking"), e);
        String cut = LlmClient.explainFailure("JSON invalido", "length", 0, 400, false);
        assertTrue(cut.contains("cortada por maxTokens=400"), cut);
        assertEquals("Respuesta vacia", LlmClient.explainFailure("Respuesta vacia", "stop", 0, 400, false));
    }
}
