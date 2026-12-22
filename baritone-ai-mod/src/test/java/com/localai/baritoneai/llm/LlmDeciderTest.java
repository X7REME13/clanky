package com.localai.baritoneai.llm;

import com.google.gson.JsonObject;
import com.localai.baritoneai.core.Advisor;
import com.localai.baritoneai.core.Animal;
import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Option;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.Pos;
import com.localai.baritoneai.core.RoutePlanner;
import com.localai.baritoneai.core.Threat;
import com.localai.baritoneai.core.WorldState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LlmDeciderTest {
    private static final List<Option> OPTIONS = List.of(
            new Option(Order.travel(0, 3000, RoutePlanner.LEFT), "sin probar", 0.5),
            new Option(Order.of(Order.Type.REFUGIO), "seguro", 0.4));

    @Test
    void picksNumberedOption() {
        Advisor.Advice a = LlmDecider.parse("{\"opcion\":2,\"plan\":[],\"motivo\":\"es de noche\"}", OPTIONS);
        assertEquals("", a.error());
        assertEquals(List.of(Order.of(Order.Type.REFUGIO)), a.plan());
        assertEquals("es de noche", a.why());
    }

    @Test
    void readsPlanWithFencesCapitalsAndMissingFields() {
        Advisor.Advice a = LlmDecider.parse("```json\n{\"Opción\":\"0\",\"PLAN\":[{\"Accion\":\"viajar rompiendo\",\"x\":\"10\",\"z\":20.4},"
                + "{\"accion\":\"cazar\",\"arg\":\"minecraft:cow\"},{\"accion\":\"esperar\"},{\"accion\":\"dormir\"}]}\n```", OPTIONS);
        assertEquals("", a.error(), a.error());
        assertEquals(List.of(new Order(Order.Type.VIAJAR_ROMPIENDO, 10, 20, ""),
                new Order(Order.Type.CAZAR, 0, 0, "minecraft:cow"), Order.waitSeconds(30)), a.plan());
        assertEquals("", a.why());
    }

    @Test
    void keepsOnlyKnownRouteNamesAndDropsUnusedFields() {
        Advisor.Advice a = LlmDecider.parse("{\"plan\":[{\"accion\":\"VIAJAR\",\"x\":1,\"z\":2,\"arg\":\"por el rio\"},"
                + "{\"accion\":\"REFUGIO\",\"x\":5,\"z\":5,\"arg\":\"aca\"}]}", OPTIONS);
        assertEquals(List.of(Order.travel(1, 2, ""), Order.of(Order.Type.REFUGIO)), a.plan());
    }

    @Test
    void rejectsUselessAnswers() {
        for (String bad : new String[]{null, "", "no se", "{\"opcion\":1", "{}", "{\"opcion\":0,\"plan\":[]}",
                "{\"opcion\":7,\"plan\":[]}", "{\"plan\":[{\"accion\":\"VOLAR\"}]}",
                "{\"plan\":[{\"accion\":\"VIAJAR\",\"x\":1}]}", "{\"plan\":[\"DORMIR\"]}"}) {
            Advisor.Advice a = LlmDecider.parse(bad, OPTIONS);
            assertFalse(a.error().isEmpty(), "deberia fallar: " + bad);
            assertTrue(a.plan().isEmpty());
        }
    }

    @Test
    void schemaListsEveryActionAndLimitsOptions() {
        JsonObject s = LlmDecider.schema(2);
        assertEquals("object", s.get("type").getAsString());
        assertFalse(s.get("additionalProperties").getAsBoolean());
        assertEquals(3, s.getAsJsonArray("required").size());
        JsonObject props = s.getAsJsonObject("properties");
        assertEquals(2, props.getAsJsonObject("opcion").get("maximum").getAsInt());
        JsonObject plan = props.getAsJsonObject("plan");
        assertEquals(3, plan.get("maxItems").getAsInt());
        JsonObject step = plan.getAsJsonObject("items");
        assertEquals(4, step.getAsJsonArray("required").size());
        assertEquals(Order.Type.values().length,
                step.getAsJsonObject("properties").getAsJsonObject("accion").getAsJsonArray("enum").size());
    }

    @Test
    void loadedPromptStaysUnderBudget() {
        String longText = "x".repeat(600);
        WorldState s = new WorldState();
        s.x = -12345;
        s.z = 23456;
        s.hp = 7;
        s.food = 4;
        s.pickTier = 1;
        s.bedItem = true;
        s.canSleep = true;
        s.sky = false;
        s.recentlyHurt = s.inLava = s.lowAir = s.stoneNear = true;
        s.timeOfDay = 12_000;
        s.bed = new Pos(-12340, 64, 23450);
        s.nearLog = "minecraft:oak_log";
        List<Threat> threats = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            threats.add(new Threat(i, "Zombificado Piglin Bruto", Threat.Kind.MELEE, 0, 0, 0, i + 1, true));
        }
        s.threats = threats;
        List<Animal> animals = new ArrayList<>();
        for (int i = 0; i < 10; i++) animals.add(new Animal("chococraft:chocobo_salvaje", i + 3));
        s.animals = animals;
        Memory m = new Memory();
        m.saved.grave = new Pos(-12000, 12, 23000);
        for (int i = 0; i < 12; i++) m.addDanger(i * 100, -12000, longText);
        List<Option> options = new ArrayList<>();
        for (int i = 0; i < 4; i++) options.add(new Option(Order.travel(-12000, 23000, RoutePlanner.RIGHT), longText, 0.4));
        List<String> tried = new ArrayList<>();
        for (int i = 0; i < 6; i++) tried.add(longText);

        String user = LlmDecider.userPrompt(new Advisor.Question("TRABADO", longText, s, m, options, tried));
        String system = LlmDecider.systemPrompt(-12000, 23000);
        double tokens = (system.length() + user.length()) / 3.5;
        assertTrue(tokens < 1000, "tokens aproximados: " + tokens + "\n" + user);
        assertEquals(6, user.split("\\(te ve\\)", -1).length - 1);
        assertEquals(4, user.substring(user.indexOf("zonas donde mori"), user.indexOf("OPCIONES")).split(";").length);
        assertTrue(user.contains("4) VIAJAR -12000 23000"));
    }
}
