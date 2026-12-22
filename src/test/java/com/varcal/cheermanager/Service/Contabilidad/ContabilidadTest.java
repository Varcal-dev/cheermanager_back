package com.varcal.cheermanager.Service.Contabilidad;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Contabilidad.PeriodoContable;
import com.varcal.cheermanager.Models.Contabilidad.PeriodoEvento;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.EgresoRequest;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.TrasladoRequest;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.TesoreriaFalsa;

/** F1 1.7a: periodos entregados, bloqueo de tesoreria y flujo de caja. Sin base de datos. */
class ContabilidadTest {
    static final LocalDate DIC = LocalDate.of(2026, 12, 1);
    static final LocalDate HOY = LocalDate.of(2026, 12, 10);

    TesoreriaFalsa t;
    PeriodoContableService p;
    FlujoCajaService flujo;
    Integer banco, caja;

    @BeforeEach
    void preparar() {
        t = new TesoreriaFalsa(true);
        p = t.periodos.servicio;
        banco = t.cuenta("Banco principal").getId();
        caja = t.cuenta("Caja general").getId();
        var cats = Fakes.proxy(CategoriaGastoRepository.class, new Repo().on("findAll", a -> t.categorias));
        flujo = new FlujoCajaService(t.movRepo, t.cuentaRepo, cats);
    }

    void egreso(Integer cuenta, String monto, LocalDate f) {
        t.servicio.registrarEgreso(new EgresoRequest(cuenta, new BigDecimal(monto), f, "Arriendo", null));
    }

    // ---------------- Periodos ----------------

    @Test
    void soloSeEntregaUnMesTerminadoYSeNumeraLaVersion() {
        assertThrows(IllegalArgumentException.class, () -> p.entregar("2026-12", HOY));        // mes en curso
        assertThrows(IllegalArgumentException.class, () -> p.entregar("2026-13", HOY));        // formato
        assertThrows(IllegalArgumentException.class, () -> p.entregar("diciembre", HOY));
        var v1 = p.entregar("2026-11", HOY);
        assertEquals("ENTREGADO", v1.estado());
        assertEquals(1, v1.version());
        assertThrows(IllegalArgumentException.class, () -> p.entregar("2026-11", HOY));        // ya entregado
        p.reabrir("2026-11", "Faltaba un gasto de noviembre");
        assertEquals("ABIERTO", p.estado("2026-11").estado());
        var v2 = p.entregar("2026-11", HOY);
        assertEquals(2, v2.version());
        var h = p.historial("2026-11");
        assertEquals(3, h.size());
        assertEquals(PeriodoEvento.ENTREGA, h.get(0).tipo());
        assertEquals(PeriodoEvento.REAPERTURA, h.get(1).tipo());
        assertEquals("Faltaba un gasto de noviembre", h.get(1).motivo());
    }

    @Test
    void reabrirExigeMotivoYQueEsteEntregado() {
        assertThrows(IllegalArgumentException.class, () -> p.reabrir("2026-11", "Se necesita corregir algo"));
        p.entregar("2026-11", HOY);
        assertThrows(RuntimeException.class, () -> p.reabrir("2026-11", " "));
        assertEquals("ENTREGADO", p.estado("2026-11").estado());
    }

    @Test
    void unMesSinFilaEstaAbierto() {
        var e = p.estado("2026-05");
        assertEquals("ABIERTO", e.estado());
        assertEquals(0, e.version());
        assertDoesNotThrow(() -> p.exigirAbierto(LocalDate.of(2026, 5, 3)));
        assertDoesNotThrow(() -> p.exigirAbierto(null));
    }

    // ---------------- Bloqueo en tesoreria ----------------

    @Test
    void enUnMesEntregadoNoSeRegistranNiSeAnulanEgresosNiTraslados() {
        LocalDate nov = LocalDate.of(2026, 11, 15);
        egreso(banco, "10000", nov);
        var traslado = t.servicio.registrarTraslado(new TrasladoRequest(caja, banco, new BigDecimal("5000"), nov, "Consignación"));
        MovimientoDinero e = t.movimientos.get(0);
        t.periodos.entregado("2026-11");
        var ex = assertThrows(IllegalArgumentException.class, () -> egreso(banco, "1000", nov));
        assertTrue(ex.getMessage().contains("entregado al contador"));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarTraslado(new TrasladoRequest(caja, banco, new BigDecimal("1000"), nov, "Otro")));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(e.getId(), "Error de digitación"));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(traslado.movimientos().get(0).id(), "Error de digitación"));
        assertTrue(t.movimientos.stream().noneMatch(MovimientoDinero::getAnulado));
        // diciembre sigue abierto
        assertDoesNotThrow(() -> egreso(banco, "1000", DIC));
    }

    @Test
    void elPagoATerceroEnMesEntregadoNoSeRegistraNiSeAnula() {
        var r = t.servicio.registrarEgresoDePago(banco, new BigDecimal("30000"), DIC, "Pago a Arriendo SAS", 77, "TRF", null, null);
        t.periodos.entregado("2026-12");
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimientoDePago(r.movimiento().getId(), "Pago duplicado"));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgresoDePago(banco, new BigDecimal("1000"), DIC, "Otro", 78, null, null, null));
    }

    @Test
    void losCobrosEnUnMesEntregadoSeBloquean() {
        // Decision 1 (dic 2026): un mes entregado al contador no admite cobros nuevos hasta reabrirlo.
        t.periodos.entregado("2026-12");
        assertThrows(IllegalArgumentException.class,
                () -> t.servicio.registrarIngreso("PAGO", 5, 2, new BigDecimal("5000"), DIC, "Pago factura"));
        assertDoesNotThrow(() -> t.servicio.registrarIngreso("PAGO", 6, 2, new BigDecimal("5000"),
                LocalDate.of(2027, 1, 5), "Pago factura"));
    }

    // ---------------- Flujo de caja ----------------

    @Test
    void elFlujoCuadraConLosSaldosPorCuenta() {
        t.servicio.registrarIngreso("PAGO", 1, 2, new BigDecimal("200000"), LocalDate.of(2026, 11, 10), "Pago factura 1"); // banco, noviembre
        egreso(banco, "50000", LocalDate.of(2026, 11, 12));
        t.servicio.registrarIngreso("PAGO", 2, 2, new BigDecimal("80000"), DIC, "Pago factura 2");                         // banco, diciembre
        t.servicio.registrarIngreso("VIAJE_ABONO", 3, 1, new BigDecimal("30000"), DIC, "Abono viaje");                      // caja, diciembre
        egreso(caja, "10000", LocalDate.of(2026, 12, 2));
        t.servicio.registrarTraslado(new TrasladoRequest(caja, banco, new BigDecimal("20000"), LocalDate.of(2026, 12, 3), "Consignación"));

        var dic = flujo.flujo("2026-12");
        var nov = flujo.flujo("2026-11");
        var bancoDic = dic.cuentas().stream().filter(c -> c.nombre().equals("Banco principal")).findFirst().get();
        var cajaDic = dic.cuentas().stream().filter(c -> c.nombre().equals("Caja general")).findFirst().get();
        // el saldo inicial de diciembre es el saldo final de noviembre, cuenta por cuenta
        for (var cn : nov.cuentas()) {
            var cd = dic.cuentas().stream().filter(c -> c.cuentaId().equals(cn.cuentaId())).findFirst().get();
            assertEquals(0, cn.saldoFinal().compareTo(cd.saldoInicial()), cn.nombre());
        }
        assertEquals(0, new BigDecimal("150000").compareTo(bancoDic.saldoInicial()));
        assertEquals(0, new BigDecimal("80000").compareTo(bancoDic.cobros()));
        assertEquals(0, new BigDecimal("20000").compareTo(bancoDic.trasladosEntrada()));
        assertEquals(0, new BigDecimal("250000").compareTo(bancoDic.saldoFinal()));
        assertEquals(0, new BigDecimal("30000").compareTo(cajaDic.cobros()));
        assertEquals(0, new BigDecimal("10000").compareTo(cajaDic.egresos()));
        assertEquals(0, new BigDecimal("20000").compareTo(cajaDic.trasladosSalida()));
        // el cuadre: saldo final de cada cuenta = saldo de Tesoreria hoy
        for (var c : t.servicio.listarCuentas()) {
            var f = dic.cuentas().stream().filter(x -> x.cuentaId().equals(c.id())).findFirst().get();
            assertEquals(0, c.saldo().compareTo(f.saldoFinal()), c.nombre());
        }
        assertEquals(0, new BigDecimal("110000").compareTo(dic.totalCobros()));
        assertEquals(0, new BigDecimal("10000").compareTo(dic.totalEgresos()));
        assertEquals(0, new BigDecimal("100000").compareTo(dic.flujoNeto()));
        assertEquals(0, dic.descuadreTraslados().signum(), "un traslado no es ingreso ni gasto: entra y sale lo mismo");
        assertEquals(0, dic.saldoInicial().add(dic.flujoNeto()).compareTo(dic.saldoFinal()), "los traslados no cambian el total");
        assertEquals(2, dic.cobrosPorOrigen().size());
        assertTrue(dic.aviso().contains("no contable"));
    }

    @Test
    void losAnuladosNoEntranYLosEgresosSeAgrupanPorCategoria() {
        egreso(banco, "40000", DIC);
        egreso(banco, "15000", DIC);
        var anulable = t.movimientos.get(1);
        t.servicio.anularMovimiento(anulable.getId(), "Error de digitación");
        var f = flujo.flujo("2026-12");
        assertEquals(0, new BigDecimal("40000").compareTo(f.totalEgresos()));
        assertEquals(1, f.egresosPorCategoria().size());
        assertEquals("Sin categoría", f.egresosPorCategoria().get(0).nombre());
    }

    @Test
    void unaCuentaConSaldoDesdeUnaFechaFuturaNoApareceAntes() {
        var c = t.cuenta("Banco principal");
        c.setFechaCorte(LocalDate.of(2026, 12, 1));
        assertTrue(flujo.flujo("2026-11").cuentas().stream().noneMatch(x -> x.nombre().equals("Banco principal")));
        assertTrue(flujo.flujo("2026-12").cuentas().stream().anyMatch(x -> x.nombre().equals("Banco principal")));
    }
}
