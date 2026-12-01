package com.varcal.cheermanager.Service.Caja;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.testsupport.Fakes;

class VentasExternasTest {

    private static final List<String> CATALOGO = List.of("Efectivo", "Transferencia bancaria",
            "Tarjeta de crédito/débito", "PSE", "Nequi/Daviplata");

    @Test
    void reconoceLoQueEnviaLaPantallaYElTextoAntiguo() {
        assertEquals(Optional.of("Efectivo"), VentasExternas.delCatalogo(" efectivo ", CATALOGO));
        assertEquals(Optional.of("Transferencia bancaria"), VentasExternas.delCatalogo("Transferencia", CATALOGO));
        assertEquals(Optional.of("Tarjeta de crédito/débito"), VentasExternas.delCatalogo("TARJETA", CATALOGO));
        assertEquals(Optional.empty(), VentasExternas.delCatalogo("Trueque", CATALOGO));
        assertEquals(Optional.empty(), VentasExternas.delCatalogo("  ", CATALOGO));
        assertEquals(Optional.empty(), VentasExternas.delCatalogo(null, CATALOGO));
    }

    @Test
    void lasVentasAntiguasSinMetodoReconocibleNoSeConfundenConEfectivo() {
        assertEquals("Sin método", VentasExternas.metodo(null, CATALOGO));
        assertEquals("Sin método", VentasExternas.metodo("", CATALOGO));
        assertEquals("Trueque", VentasExternas.metodo(" Trueque ", CATALOGO));
    }

    @Test
    void agrupaPorElMetodoDelCatalogo() {
        List<CajaService.Linea> r = VentasExternas.porMetodo(List.of(
                new Object[] { "Efectivo", 1L, new BigDecimal("10") },
                new Object[] { "efectivo", 2L, new BigDecimal("5") },
                new Object[] { null, 1L, new BigDecimal("3") }), CATALOGO);
        assertEquals(2, r.size());
        assertEquals("Efectivo", r.get(0).nombre());
        assertEquals(3, r.get(0).cantidad());
        assertTrue(Fakes.igual("15", r.get(0).total()));
        assertEquals("Sin método", r.get(1).nombre());
    }
}
