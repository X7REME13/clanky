package com.localai.baritoneai.llm;

import com.localai.baritoneai.AiConfig;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Story;
import com.localai.baritoneai.core.Storyteller;
import com.localai.baritoneai.core.WorldState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LlmStorytellerTest {
    @Test
    void leeUnCapitulo() {
        Storyteller.Chapter c = LlmStoryteller.parse("{\"titulo\":\"La mina\",\"plan\":[{\"accion\":\"PIEDRA\",\"x\":0,\"z\":0,\"arg\":\"\"}],"
                + "\"decir\":\"voy a picar\",\"recuerdo\":\"\",\"lore\":\"mi pico se llama Rita\"}");
        assertEquals("", c.error());
        assertEquals(List.of(Order.of(Order.Type.PIEDRA)), c.plan());
        assertEquals("mi pico se llama Rita", c.lore());
        assertFalse(LlmStoryteller.parse("{\"titulo\":\"x\",\"plan\":[]}").error().isEmpty());
        assertFalse(LlmStoryteller.parse("habia una vez").error().isEmpty());
    }

    @Test
    void unaHistoriaLargaEntraEnElContexto() {
        Story story = new Story(new Story.Data());
        String filler = " con muchos detalles que alargan bastante la frase hasta ocupar todo el lugar que se le permite usar aca";
        for (int i = 0; i < 300; i++) {
            story.closeChapter("dia " + i, "capitulo" + i, "recorri zona" + i + filler);
            story.tell("relato" + i + filler);
            story.addLore("leyenda" + i + " heroe" + i + " reino" + i + filler);
            story.asked("Jugador" + i);
        }
        String all = LlmStoryteller.systemPrompt(new AiConfig().getPersonaPrompt())
                + LlmStoryteller.userPrompt(new WorldState(), new Memory(), story, List.of());
        assertTrue(all.length() / 3.5 < 3000, "tokens: " + all.length() / 3.5);
        assertTrue(all.contains("relato299"));
    }
}
