package com.varcal.cheermanager.Service.Tesoreria;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.CuentaRequest;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.TesoreriaFalsa;

/** Cuentas, mapeo de metodos y libro de movimientos (F1 1.1). Sin base de datos. */
class TesoreriaServiceTest {
    static final LocalDate HOY = LocalDate.of(2026, 12, 1);

    @Test
    void unClubNuevoTraeCajaYBancoConSuMapeo() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        assertEquals(2, t.cuentas.size());
        assertEquals("EFECTIVO", t.cuenta("Caja general").getTipo());
        assertEquals("BANCO", t.cuenta("Banco principal").getTipo());
        var mapeo = t.servicio.listarMapeos();
        assertEquals(3, mapeo.size());
        assertEquals("Caja general", mapeo.stream().filter(m -> m.metodo().equals("Efectivo")).findFirst().orElseThrow().cuentaNombre());
        assertEquals("Banco principal", mapeo.stream().filter(m -> m.metodo().equals("Tarjeta")).findFirst().orElseThrow().cuentaNombre());
    }

    @Test
    void elIngresoEsIdempotenteYSumaAlSaldoConElSaldoInicial() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        t.servicio.actualizarCuenta(t.cuenta("Caja general").getId(),
                new CuentaRequest("Caja general", "EFECTIVO", new BigDecimal("10000"), null));
        MovimientoDinero a = t.servicio.registrarIngreso("PAGO", 7, 1, new BigDecimal("5000"), HOY, "Pago factura 1");
        MovimientoDinero b = t.servicio.registrarIngreso("PAGO", 7, 1, new BigDecimal("5000"), HOY, "Pago factura 1");
        assertSame(a, b);
        assertEquals(1, t.movimientos.size());
        var caja = t.servicio.listarCuentas().stream().filter(c -> c.nombre().equals("Caja general")).findFirst().orElseThrow();
        assertTrue(Fakes.igual("15000", caja.saldo()));
        assertTrue(Fakes.igual("10000", caja.saldoInicial()));
    }

    @Test
    void anularPorOrigenNoSumaYNoFallaSiNoHayMovimiento() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        t.servicio.registrarIngreso("PAGO", 1, 2, new BigDecimal("8000"), HOY, "x");
        t.servicio.anularPorOrigen("PAGO", 1);
        t.servicio.anularPorOrigen("PAGO", 1);   // otra vez: nada
        t.servicio.anularPorOrigen("PAGO", 999); // sin movimiento: nada
        assertTrue(t.movimientos.get(0).getAnulado());
        assertNotNull(t.movimientos.get(0).getAnuladoEn());
        var banco = t.servicio.listarCuentas().stream().filter(c -> c.nombre().equals("Banco principal")).findFirst().orElseThrow();
        assertTrue(Fakes.igual("0", banco.saldo()));
    }

    @Test
    void sinMapeoCaeEnLaPrimeraCuentaActivaYSinCuentasNoRegistraNiFalla() {
        TesoreriaFalsa t = new TesoreriaFalsa(false);
        assertNull(t.servicio.registrarIngreso("PAGO", 1, 1, new BigDecimal("100"), HOY, "sin cuentas"));
        assertTrue(t.movimientos.isEmpty());
        t.servicio.crearCuenta(new CuentaRequest("Zeta", "OTRO", null, null));
        t.servicio.crearCuenta(new CuentaRequest("Alfa", "OTRO", null, null));
        MovimientoDinero m = t.servicio.registrarIngreso("PAGO", 2, 3, new BigDecimal("100"), HOY, "sin mapeo");
        assertEquals(t.cuenta("Alfa").getId(), m.getCuentaId());
    }

    @Test
    void montoCeroONegativoNoGeneraMovimiento() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        assertNull(t.servicio.registrarIngreso("PAGO", 1, 1, BigDecimal.ZERO, HOY, "x"));
        assertNull(t.servicio.registrarIngreso("PAGO", 2, 1, new BigDecimal("-5"), HOY, "x"));
        assertTrue(t.movimientos.isEmpty());
    }

    @Test
    void validacionesDeCuenta() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        assertThrows(IllegalArgumentException.class, () -> t.servicio.crearCuenta(new CuentaRequest(" ", "BANCO", null, null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.crearCuenta(new CuentaRequest("Otra", "CRIPTO", null, null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.crearCuenta(new CuentaRequest("Otra", "BANCO", new BigDecimal("-1"), null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.crearCuenta(new CuentaRequest("Otra", "BANCO", new BigDecimal("1.234"), null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.crearCuenta(new CuentaRequest("banco PRINCIPAL", "BANCO", null, null)));
        assertEquals(3, t.servicio.crearCuenta(new CuentaRequest("Nequi del club", "otro", new BigDecimal("2500.50"), null)).id() == null ? 0 : 3);
        assertEquals("OTRO", t.cuenta("Nequi del club").getTipo());
        // renombrar a su propio nombre es valido
        t.servicio.actualizarCuenta(t.cuenta("Caja general").getId(), new CuentaRequest("Caja general", "EFECTIVO", null, null));
    }

    @Test
    void noSeDesactivaUnaCuentaConMetodosAsignadosYNoSeAsignaUnaDesactivada() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer banco = t.cuenta("Banco principal").getId();
        var e = assertThrows(IllegalArgumentException.class,
                () -> t.servicio.actualizarCuenta(banco, new CuentaRequest("Banco principal", "BANCO", null, false)));
        assertTrue(e.getMessage().contains("métodos de pago"));
        // moviendo todos sus metodos a la caja, ya se puede desactivar
        t.servicio.asignarMapeo(2, t.cuenta("Caja general").getId());
        t.servicio.asignarMapeo(3, t.cuenta("Caja general").getId());
        t.servicio.actualizarCuenta(banco, new CuentaRequest("Banco principal", "BANCO", null, false));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.asignarMapeo(1, banco));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.asignarMapeo(99, t.cuenta("Caja general").getId()));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.asignarMapeo(1, null));
    }

    @Test
    void cambiarElMapeoSoloAfectaLosCobrosNuevos() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        MovimientoDinero antes = t.servicio.registrarIngreso("PAGO", 1, 2, new BigDecimal("100"), HOY, "a");
        t.servicio.asignarMapeo(2, t.cuenta("Caja general").getId());
        MovimientoDinero despues = t.servicio.registrarIngreso("PAGO", 2, 2, new BigDecimal("100"), HOY, "b");
        assertEquals(t.cuenta("Banco principal").getId(), antes.getCuentaId());
        assertEquals(t.cuenta("Caja general").getId(), despues.getCuentaId());
    }
}
