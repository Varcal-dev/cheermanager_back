package com.varcal.cheermanager.Service.Caja;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Caja.ConciliacionService.InformeExtracto;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.EgresoRequest;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.TrasladoRequest;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.TesoreriaFalsa;

/** F1 1.6: conciliacion de egresos y de las entradas/salidas de traslado contra el extracto. Sin base de datos. */
class ConciliacionMovimientosTest {
    static final LocalDate HOY = LocalDate.of(2026, 12, 1);

    TesoreriaFalsa t;
    ConciliacionService c;
    Integer banco;
    Integer caja;

    @BeforeEach
    void preparar() {
        t = new TesoreriaFalsa(true);
        banco = t.cuenta("Banco principal").getId();
        caja = t.cuenta("Caja general").getId();
        var pagos = Fakes.proxy(PagoRepository.class, new Repo().on("findNoEfectivoPagadosEnRango", a -> List.of()));
        // el repositorio de movimientos y de cuentas son los mismos que usa la tesoreria falsa
        c = new ConciliacionService(pagos, null, t.movRepo, t.cuentaRepo);
    }

    MovimientoDinero egreso(Integer cuenta, String monto, LocalDate fecha, String ref) {
        return t.servicio.registrarEgreso(new EgresoRequest(cuenta, new BigDecimal(monto), fecha, "Arriendo", ref))
                .movimientos().stream().findFirst().map(d -> t.movimientos.stream().filter(m -> m.getId().equals(d.id())).findFirst().get()).get();
    }

    InformeExtracto extracto(String... filas) {
        String csv = "fecha,valor,descripcion,referencia\n" + String.join("\n", filas) + "\n";
        return c.analizarExtracto(csv.getBytes(StandardCharsets.UTF_8), 3);
    }

    @Test
    void laLineaNegativaDelExtractoSugiereElEgresoDelBanco() {
        MovimientoDinero e = egreso(banco, "50000", HOY, "TRF-9981");
        var r = extracto("2026-12-01,-50000,PAGO PSE,TRF-9981");
        assertEquals(1, r.lineasLeidas());
        assertEquals(1, r.sugerencias().size());
        var s = r.sugerencias().get(0);
        assertEquals(e.getId(), s.movimientoId());
        assertNull(s.pagoId());
        assertTrue(s.detalleMovimiento().startsWith("Arriendo"));
        assertEquals(0, new BigDecimal("-50000").compareTo(s.valor()));
        assertEquals("REFERENCIA", s.criterio());
        assertTrue(r.lineasSinPago().isEmpty());
    }

    @Test
    void conciliarYDesconciliarUnEgreso() {
        MovimientoDinero e = egreso(banco, "50000", HOY, null);
        assertEquals(1, c.marcarMovimientos(List.of(e.getId()), true));
        assertNotNull(e.getConciliadoEn());
        assertEquals(0, c.marcarMovimientos(List.of(e.getId()), true), "repetir no cambia nada");
        assertTrue(c.listarMovimientos(HOY, HOY, true).get(0).conciliado());
        // un movimiento conciliado ya no se ofrece como sugerencia
        assertTrue(extracto("2026-12-01,-50000,PAGO,").sugerencias().isEmpty());
        assertEquals(1, c.marcarMovimientos(List.of(e.getId()), false));
        assertNull(e.getConciliadoEn());
        assertNull(e.getConciliadoPor());
    }

    @Test
    void unEgresoConciliadoNoSeAnulaHastaQuitarLaConciliacion() {
        MovimientoDinero e = egreso(banco, "50000", HOY, null);
        c.marcarMovimientos(List.of(e.getId()), true);
        var ex = assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(e.getId(), "Error de digitación"));
        assertTrue(ex.getMessage().contains("conciliado"));
        assertFalse(e.getAnulado());
        c.marcarMovimientos(List.of(e.getId()), false);
        assertDoesNotThrow(() -> t.servicio.anularMovimiento(e.getId(), "Error de digitación"));
        assertTrue(e.getAnulado());
    }

    @Test
    void unPagoATerceroConciliadoNoSeAnula() {
        var r = t.servicio.registrarEgresoDePago(banco, new BigDecimal("30000"), HOY, "Pago a Arriendo SAS", 77, "TRF-1", null, null);
        MovimientoDinero m = r.movimiento();
        c.marcarMovimientos(List.of(m.getId()), true);
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimientoDePago(m.getId(), "Pago duplicado"));
        c.marcarMovimientos(List.of(m.getId()), false);
        assertDoesNotThrow(() -> t.servicio.anularMovimientoDePago(m.getId(), "Pago duplicado"));
    }

    @Test
    void unTrasladoConciliadoEnUnaPataNoSeAnula() {
        var res = t.servicio.registrarTraslado(new TrasladoRequest(caja, banco, new BigDecimal("100000"), HOY, "Consignación"));
        MovimientoDinero entrada = t.movimientos.stream().filter(m -> m.getCuentaId().equals(banco)).findFirst().get();
        c.marcarMovimientos(List.of(entrada.getId()), true);
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(entrada.getId(), "Se hizo por error"));
        assertTrue(t.movimientos.stream().noneMatch(MovimientoDinero::getAnulado), "ninguna pata queda anulada");
        assertEquals(2, res.movimientos().size());
    }

    @Test
    void laEntradaDeUnTrasladoSeConcilia_laSalidaDeEfectivoNo() {
        t.servicio.registrarTraslado(new TrasladoRequest(caja, banco, new BigDecimal("100000"), HOY, "Consignación"));
        var r = extracto("2026-12-01,100000,CONSIGNACION EFECTIVO,", "2026-12-01,-100000,OTRA SALIDA,");
        assertEquals(1, r.sugerencias().size());
        assertEquals("INGRESO", t.movimientos.stream().filter(m -> m.getId().equals(r.sugerencias().get(0).movimientoId())).findFirst().get().getTipo());
        assertEquals(1, r.lineasSinPago().size());
        assertEquals(0, new BigDecimal("-100000").compareTo(r.lineasSinPago().get(0).valor()));
        MovimientoDinero salidaEfectivo = t.movimientos.stream().filter(m -> m.getCuentaId().equals(caja)).findFirst().get();
        assertThrows(RuntimeException.class, () -> c.marcarMovimientos(List.of(salidaEfectivo.getId()), true));
    }

    @Test
    void efectivoCobrosYAnuladosNoSeConcilian() {
        MovimientoDinero enCaja = egreso(caja, "10000", HOY, null);
        assertThrows(RuntimeException.class, () -> c.marcarMovimientos(List.of(enCaja.getId()), true));
        MovimientoDinero cobro = t.servicio.registrarIngreso("PAGO", 5, 2, new BigDecimal("5000"), HOY, "Pago factura");
        assertThrows(RuntimeException.class, () -> c.marcarMovimientos(List.of(cobro.getId()), true));
        MovimientoDinero e = egreso(banco, "20000", HOY, null);
        t.servicio.anularMovimiento(e.getId(), "Error de digitación");
        assertThrows(RuntimeException.class, () -> c.marcarMovimientos(List.of(e.getId()), true));
        assertThrows(RuntimeException.class, () -> c.marcarMovimientos(List.of(), true));
        assertThrows(RuntimeException.class, () -> c.marcarMovimientos(List.of(9999), true));
        assertTrue(c.listarMovimientos(HOY, HOY, null).isEmpty(), "solo lo vigente de cuentas no efectivo, sin cobros de pagos");
    }

    @Test
    void lineasYMovimientosSinPareja() {
        egreso(banco, "40000", HOY, null);                       // sin linea
        var r = extracto("2026-12-01,-12345,COMISION BANCARIA,", "2026-12-01,0,SIN VALOR,");
        assertEquals(1, r.lineasLeidas());
        assertEquals(1, r.lineasIgnoradas());
        assertTrue(r.sugerencias().isEmpty());
        assertEquals(1, r.lineasSinPago().size());
        assertEquals(1, r.movimientosSinLinea().size());
        assertEquals(0, new BigDecimal("40000").compareTo(r.movimientosSinLinea().get(0).monto()));
    }

    @Test
    void dosLineasIgualesNoUsanElMismoEgresoDosVeces() {
        egreso(banco, "50000", HOY, null);
        var r = extracto("2026-12-01,-50000,A,", "2026-12-01,-50000,B,");
        assertEquals(1, r.sugerencias().size());
        assertEquals(1, r.lineasSinPago().size());
    }

    @Test
    void elSignoDecideContraQueSeBusca() {
        egreso(banco, "50000", HOY, null);
        // una entrada de 50.000 no cruza con un egreso de 50.000
        var r = extracto("2026-12-01,50000,ABONO,");
        assertTrue(r.sugerencias().isEmpty());
        assertEquals(1, r.lineasSinPago().size());
        assertEquals(0, new BigDecimal("50000").compareTo(r.lineasSinPago().get(0).valor()));
    }
}
