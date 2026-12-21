package com.localai.baritoneai.llm;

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
        String line = LlmTransport.describeCall(root, "stop", 0, 6200);
        assertEquals("modelo=Qwen3.5-9B-Q4_K_M.gguf prompt=3100 (cache 2400) resp=180 34.6tok/s 6.2s fin=stop", line);
    }

    @Test
    void toleratesMissingFields() {
        JsonObject root = JsonParser.parseString("{}").getAsJsonObject();
        assertEquals("modelo=? prompt=-1 resp=-1 0.5s fin=?", LlmTransport.describeCall(root, "", 0, 500));
    }

    @Test
    void nullContentIsEmptyNotACrash() {
        JsonObject msg = JsonParser.parseString("{\"content\":null,\"reasoning_content\":\"pienso...\"}").getAsJsonObject();
        assertEquals("", LlmTransport.stringOrEmpty(msg, "content"));
        assertEquals("pienso...", LlmTransport.stringOrEmpty(msg, "reasoning_content"));
    }

    @Test
    void explainsWhenThinkingAteAllTokens() {
        String e = LlmTransport.explainFailure("Respuesta vacia", "length", 1500, 768, true);
        assertTrue(e.contains("pensando"), e);
        assertTrue(e.contains("enableThinking"), e);
        String cut = LlmTransport.explainFailure("JSON invalido", "length", 0, 400, false);
        assertTrue(cut.contains("cortada por maxTokens=400"), cut);
        assertEquals("Respuesta vacia", LlmTransport.explainFailure("Respuesta vacia", "stop", 0, 400, false));
    }
}
