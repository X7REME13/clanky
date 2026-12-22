package com.localai.baritoneai.game;

import com.localai.baritoneai.core.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChatOrdersTest {

    private static ChatOrders.Command ir(int x, int z) {
        return new ChatOrders.Command(ChatOrders.Kind.IR, x, z);
    }

    private static ChatOrders.Command simple(ChatOrders.Kind kind) {
        return new ChatOrders.Command(kind, 0, 0);
    }

    @Test
    void irConFrasesBasicas() {
        assertEquals(ir(100, 200), ChatOrders.parse("ve a 100 200"));
        assertEquals(ir(100, 200), ChatOrders.parse("anda a 100 200"));
        assertEquals(ir(100, 200), ChatOrders.parse("ir a 100 200"));
        assertEquals(ir(100, 200), ChatOrders.parse("goto 100 200"));
    }

    @Test
    void irIgnoraMayusculasTildesYSignos() {
        assertEquals(ir(10, 20), ChatOrders.parse("VE A 10 20"));
        assertEquals(ir(10, 20), ChatOrders.parse("ándá a 10 20"));
        assertEquals(ir(10, 20), ChatOrders.parse("  ve   a   10    20  "));
        assertEquals(ir(10, 20), ChatOrders.parse("ve a (10, 20)!"));
        assertEquals(ir(10, 20), ChatOrders.parse("¿ve a 10 20?"));
        assertEquals(ir(10, 20), ChatOrders.parse("ve a 10 20."));
    }

    @Test
    void irAceptaComasComoSeparador() {
        assertEquals(ir(100, 200), ChatOrders.parse("ve a 100, 200"));
        assertEquals(ir(100, 200), ChatOrders.parse("goto 100,200"));
        assertEquals(ir(100, 200), ChatOrders.parse("goto 100, 64, 200"));
    }

    @Test
    void irConTresNumerosIgnoraY() {
        assertEquals(ir(100, 200), ChatOrders.parse("ve a 100 64 200"));
        assertEquals(ir(100, 200), ChatOrders.parse("goto 100 -999 200"));
        assertEquals(ir(100, -200), ChatOrders.parse("goto 100 64 -200"));
    }

    @Test
    void irAceptaNegativosYCero() {
        assertEquals(ir(-100, -200), ChatOrders.parse("ve a -100 -200"));
        assertEquals(ir(0, 0), ChatOrders.parse("ve a 0 0"));
        assertEquals(ir(5, -5), ChatOrders.parse("Ve A 5, -5"));
    }

    @Test
    void irAceptaElLimiteAbsoluto() {
        assertEquals(ir(30000000, -30000000), ChatOrders.parse("goto 30000000 -30000000"));
    }

    @Test
    void irConCoordenadaFueraDeRangoEsNull() {
        assertNull(ChatOrders.parse("ve a 30000001 0"));
        assertNull(ChatOrders.parse("goto -30000001 0"));
        assertNull(ChatOrders.parse("ve a 0 -2147483648"));
        assertNull(ChatOrders.parse("ve a 99999999999999 1"));
    }

    @Test
    void irMalformadoEsNull() {
        assertNull(ChatOrders.parse("ve a"));
        assertNull(ChatOrders.parse("ve a 1"));
        assertNull(ChatOrders.parse("ve a 1 2 3 4"));
        assertNull(ChatOrders.parse("ve a x z"));
        assertNull(ChatOrders.parse("ve a 1 -"));
        assertNull(ChatOrders.parse("ve a 100-200"));
        assertNull(ChatOrders.parse("ve a 10 20 por favor"));
        assertNull(ChatOrders.parse("ve a 10 20 y 30"));
        assertNull(ChatOrders.parse("ve a 10.5 20"));
        assertNull(ChatOrders.parse("ve a 1.5.2 20"));
        assertNull(ChatOrders.parse("goto"));
        assertNull(ChatOrders.parse("ir a"));
    }

    @Test
    void frasesDeIrQueNoSonOrdenes() {
        assertNull(ChatOrders.parse("ve a casa"));
        assertNull(ChatOrders.parse("ve"));
        assertNull(ChatOrders.parse("dale ve a 10 20"));
        assertNull(ChatOrders.parse("ve a la casa 10 20"));
        assertNull(ChatOrders.parse("quiero que vayas a 10 20"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"para", "pará", "PARA", "quieto", "stop", "frena", "para!", "¡para!", "frena."})
    void paraEsOrden(String texto) {
        assertEquals(simple(ChatOrders.Kind.PARAR), ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"para que sirve esto", "para de hablar", "paralelo", "parar", "no pares", "frena un poco"})
    void paraNoEsOrdenCuandoNoEsFraseCompleta(String texto) {
        assertNull(ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"segui", "seguí", "SEGUÍ", "continua", "dale segui", "Dale, seguí!"})
    void seguirEsOrden(String texto) {
        assertEquals(simple(ChatOrders.Kind.SEGUIR), ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sigue", "seguir", "segui por favor", "no segui", "continuar", "dale"})
    void seguirNegativos(String texto) {
        assertNull(ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"estado", "status", "Estado!", "STATUS."})
    void estadoEsOrden(String texto) {
        assertEquals(simple(ChatOrders.Kind.ESTADO), ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"estado del server", "status del server", "como estas estado", "estados"})
    void estadoNegativos(String texto) {
        assertNull(ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tumba", "busca tu tumba", "Busca tu tumba!", "TUMBA."})
    void tumbaEsOrden(String texto) {
        assertEquals(simple(ChatOrders.Kind.TUMBA), ChatOrders.parse(texto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"donde esta tu tumba", "tumba de steve", "busca la tumba", "tumbas"})
    void tumbaNegativos(String texto) {
        assertNull(ChatOrders.parse(texto));
    }

    @Test
    void vacioYNullSonNull() {
        assertNull(ChatOrders.parse(null));
        assertNull(ChatOrders.parse(""));
        assertNull(ChatOrders.parse("   "));
        assertNull(ChatOrders.parse("!!!"));
    }

    @Test
    void textoComunNoEsOrden() {
        assertNull(ChatOrders.parse("hola como andas"));
        assertNull(ChatOrders.parse("para que sirve esto"));
        assertNull(ChatOrders.parse("que onda con el server"));
    }

    @Test
    void tareasConcretas() {
        assertEquals(simple(ChatOrders.Kind.VENIR), ChatOrders.parse("vení!"));
        assertEquals(simple(ChatOrders.Kind.ACOMPANAR), ChatOrders.parse("Seguime"));
        assertEquals(simple(ChatOrders.Kind.SEGUIR), ChatOrders.parse("seguí"));
        assertEquals(simple(ChatOrders.Kind.CAMPAMENTO), ChatOrders.parse("volvé al campamento"));
        assertEquals(Order.Type.MADERA, ChatOrders.parse("talá").task());
        assertEquals(Order.Type.DORMIR, ChatOrders.parse("dormí").task());
        assertNull(ChatOrders.parse("tala todo el bosque"), "eso lo interpreta el modelo");
    }
}
