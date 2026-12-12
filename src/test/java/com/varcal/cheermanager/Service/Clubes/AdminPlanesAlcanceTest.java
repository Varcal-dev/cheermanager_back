package com.varcal.cheermanager.Service.Clubes;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Service.Clubes.AdminPlanesService.Alcance;

/** A quien afecta un cambio de precio: todos, solo nuevos o personalizado. */
class AdminPlanesAlcanceTest {

    static final List<Integer> SIN_PACTADO = List.of(2, 3, 4);

    @Test
    void a_todos_no_se_congela_a_nadie() {
        assertTrue(AdminPlanesService.aCongelar(new Alcance("TODOS", null), SIN_PACTADO).isEmpty());
    }

    @Test
    void solo_nuevos_congela_el_precio_anterior_de_todos_los_clubes_actuales() {
        assertEquals(List.of(2, 3, 4), AdminPlanesService.aCongelar(new Alcance("NUEVOS", null), SIN_PACTADO));
    }

    @Test
    void personalizado_congela_a_los_que_no_se_eligieron() {
        assertEquals(List.of(3), AdminPlanesService.aCongelar(new Alcance("PERSONALIZADO", List.of(2, 4)), SIN_PACTADO));
    }

    @Test
    void personalizado_libera_el_precio_pactado_solo_de_los_elegidos() {
        Alcance a = new Alcance("PERSONALIZADO", List.of(5));
        assertEquals(List.of(5), AdminPlanesService.aLiberar(a, List.of(5, 6)));
    }

    @Test
    void a_todos_y_solo_nuevos_respetan_lo_pactado() {
        assertTrue(AdminPlanesService.aLiberar(new Alcance("TODOS", null), List.of(5, 6)).isEmpty());
        assertTrue(AdminPlanesService.aLiberar(new Alcance("NUEVOS", null), List.of(5, 6)).isEmpty());
    }

    @Test
    void el_alcance_es_obligatorio_y_debe_ser_valido() {
        Set<Integer> clubes = Set.of(2, 3);
        assertThrows(RuntimeException.class, () -> AdminPlanesService.validarAlcance(null, clubes));
        assertThrows(RuntimeException.class, () -> AdminPlanesService.validarAlcance(new Alcance(null, null), clubes));
        assertThrows(RuntimeException.class, () -> AdminPlanesService.validarAlcance(new Alcance("OTRO", null), clubes));
        assertDoesNotThrow(() -> AdminPlanesService.validarAlcance(new Alcance("TODOS", null), clubes));
        assertDoesNotThrow(() -> AdminPlanesService.validarAlcance(new Alcance("NUEVOS", null), clubes));
    }

    @Test
    void personalizado_exige_clubes_del_plan() {
        Set<Integer> clubes = Set.of(2, 3);
        assertThrows(RuntimeException.class,
                () -> AdminPlanesService.validarAlcance(new Alcance("PERSONALIZADO", List.of()), clubes));
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> AdminPlanesService.validarAlcance(new Alcance("PERSONALIZADO", List.of(2, 9)), clubes));
        assertTrue(ex.getMessage().contains("9"));
        assertDoesNotThrow(() -> AdminPlanesService.validarAlcance(new Alcance("PERSONALIZADO", List.of(2, 3)), clubes));
    }

    @Test
    void precio_debe_ser_positivo_con_dos_decimales() {
        assertDoesNotThrow(() -> AdminPlanesService.validarPrecio(new BigDecimal("199900.50"), "El precio"));
        assertDoesNotThrow(() -> AdminPlanesService.validarPrecio(BigDecimal.ZERO, "El precio"));
        assertThrows(RuntimeException.class, () -> AdminPlanesService.validarPrecio(new BigDecimal("-1"), "El precio"));
        assertThrows(RuntimeException.class, () -> AdminPlanesService.validarPrecio(new BigDecimal("1.005"), "El precio"));
        assertThrows(RuntimeException.class,
                () -> AdminPlanesService.validarPrecio(new BigDecimal("99999999999"), "El precio"));
    }

    @Test
    void cambio_ignora_la_escala_y_distingue_null() {
        assertFalse(AdminPlanesService.cambio(new BigDecimal("100"), new BigDecimal("100.00")));
        assertFalse(AdminPlanesService.cambio(null, null));
        assertTrue(AdminPlanesService.cambio(null, BigDecimal.ZERO));
        assertTrue(AdminPlanesService.cambio(new BigDecimal("100"), null));
        assertTrue(AdminPlanesService.cambio(new BigDecimal("100"), new BigDecimal("101")));
    }
}
