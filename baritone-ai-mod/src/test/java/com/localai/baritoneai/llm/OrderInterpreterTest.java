package com.localai.baritoneai.llm;

import com.localai.baritoneai.core.Memory;
import com.localai.baritoneai.core.Order;
import com.localai.baritoneai.core.WorldState;
import com.localai.baritoneai.game.ChatOrders;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderInterpreterTest {
    private static OrderInterpreter.Result parse(String json) {
        return OrderInterpreter.parse(json);
    }

    @Test
    void traduceTareasYOrdenes() {
        OrderInterpreter.Result r = parse("{\"tipo\":\"tarea\",\"x\":0,\"z\":0,\"plan\":[{\"accion\":\"MADERA\",\"x\":0,\"z\":0,\"arg\":\"\"},"
                + "{\"accion\":\"CAZAR\",\"x\":0,\"z\":0,\"arg\":\"sheep\"}]}");
        assertEquals(List.of(Order.of(Order.Type.MADERA), new Order(Order.Type.CAZAR, 0, 0, "sheep")), r.plan());
        assertEquals(ChatOrders.Kind.ACOMPANAR, parse("{\"tipo\":\"seguirme\"}").command().kind());
        assertEquals(new ChatOrders.Command(ChatOrders.Kind.IR, 5, -7), parse("{\"tipo\":\"ir\",\"x\":5,\"z\":-7}").command());
    }

    @Test
    void laCharlaNoEsUnaOrden() {
        OrderInterpreter.Result r = parse("{\"tipo\":\"charla\",\"x\":0,\"z\":0,\"plan\":[]}");
        assertNull(r.command());
        assertTrue(r.plan().isEmpty() && r.error().isEmpty());
    }

    @Test
    void loQueNoSirveEsErrorYNoUnaOrden() {
        for (String bad : List.of("hola", "{\"tipo\":\"volar\"}", "{\"tipo\":\"tarea\",\"plan\":[]}", "{\"tipo\":\"ir\"}",
                "{\"tipo\":\"tarea\",\"plan\":[{\"accion\":\"TNT\"}]}")) {
            assertFalse(parse(bad).error().isEmpty(), bad);
        }
    }

    @Test
    void noAceptaCoordenadasInventadas() {
        OrderInterpreter.Result r = parse("{\"tipo\":\"ir\",\"x\":100,\"z\":-200}");
        assertTrue(OrderInterpreter.checkCoordinates(r, "che andate para 100, -200 dale").error().isEmpty());
        assertFalse(OrderInterpreter.checkCoordinates(r, "andate para el bosque").error().isEmpty());
        assertFalse(OrderInterpreter.checkCoordinates(r, "andate a -100 -200").error().isEmpty());
        assertFalse(OrderInterpreter.checkCoordinates(r, "andate a 1000 -200").error().isEmpty());
        OrderInterpreter.Result plan = parse("{\"tipo\":\"tarea\",\"plan\":[{\"accion\":\"VIAJAR\",\"x\":9,\"z\":9}]}");
        assertFalse(OrderInterpreter.checkCoordinates(plan, "anda por ahi").error().isEmpty());
    }

    @Test
    void elPedidoEntraEnElPrompt() {
        String user = LlmDecider.userPrompt(new com.localai.baritoneai.core.Advisor.Question("ACTUAL", "un jugador te hablo",
                new WorldState(), new Memory(), List.of(), List.of()));
        assertTrue((OrderInterpreter.systemPrompt().length() + user.length() + 240) / 3.5 < 1100);
    }
}
