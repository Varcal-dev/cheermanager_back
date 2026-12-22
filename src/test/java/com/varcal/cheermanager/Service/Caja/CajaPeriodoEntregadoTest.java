package com.varcal.cheermanager.Service.Caja;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.repository.Financiero.CierreCajaRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.PeriodosFalsos;

/** Decision 1: cobrar, confirmar o anular pagos y ventas a externos en un mes entregado al contador se bloquea. */
class CajaPeriodoEntregadoTest {

    private CajaService caja(PeriodosFalsos periodos) {
        Repo cierres = new Repo().on("findByFecha", a -> Optional.empty());
        CajaService c = new CajaService(null, Fakes.proxy(CierreCajaRepository.class, cierres), null, null, null, null);
        ReflectionTestUtils.setField(c, "periodos", periodos.servicio);
        return c;
    }

    @Test
    void conElMesEntregadoNoSePuedeCobrarNiVenderNiAnular() {
        PeriodosFalsos periodos = new PeriodosFalsos();
        periodos.entregado("2026-11");
        CajaService caja = caja(periodos);
        LocalDate enNoviembre = LocalDate.of(2026, 11, 20);
        var e = assertThrows(IllegalArgumentException.class, () -> caja.exigirDiaAbierto(enNoviembre));
        assertTrue(e.getMessage().contains("entregado"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> caja.exigirDiaAbiertoParaVenta(enNoviembre));
    }

    @Test
    void otroMesSigueAbierto() {
        PeriodosFalsos periodos = new PeriodosFalsos();
        periodos.entregado("2026-11");
        CajaService caja = caja(periodos);
        assertDoesNotThrow(() -> caja.exigirDiaAbierto(LocalDate.of(2026, 12, 2)));
    }
}
