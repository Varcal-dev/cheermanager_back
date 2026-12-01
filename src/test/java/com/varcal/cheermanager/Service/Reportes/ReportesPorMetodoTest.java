package com.varcal.cheermanager.Service.Reportes;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Service.Caja.CajaService;
import com.varcal.cheermanager.testsupport.Fakes;

/** Lo cobrado por metodo suma pagos y ventas a externos (F0-3). */
class ReportesPorMetodoTest {

    @Test
    void sumaPorNombreYOrdenaDeMayorAMenor() {
        List<ReportesService.Item> r = ReportesService.sumarPorMetodo(
                List.of(new ReportesService.Item("PSE", new BigDecimal("500"), 1),
                        new ReportesService.Item("Efectivo", new BigDecimal("100"), 2)),
                List.of(new CajaService.Linea("Efectivo", 3, new BigDecimal("900")),
                        new CajaService.Linea("Sin método", 1, new BigDecimal("50"))));
        assertEquals(List.of("Efectivo", "PSE", "Sin método"), r.stream().map(ReportesService.Item::nombre).toList());
        assertTrue(Fakes.igual("1000", r.get(0).monto()));
        assertEquals(5, r.get(0).cantidad());
    }
}
