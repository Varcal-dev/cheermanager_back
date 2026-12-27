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
    void unIngresoEnUnMesEntregadoAlContadorSeBloqueaYNoDejaMovimiento() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        t.periodos.entregado("2026-12");
        var e = assertThrows(IllegalArgumentException.class,
                () -> t.servicio.registrarIngreso("VIAJE_ABONO", 1, 2, new BigDecimal("5000"), HOY, "abono"));
        assertTrue(e.getMessage().contains("entregado"), e.getMessage());
        assertTrue(t.movimientos.isEmpty());
    }

    @Test
    void anularUnIngresoDeUnMesEntregadoSeBloquea() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        t.servicio.registrarIngreso("PAGO", 7, 2, new BigDecimal("5000"), HOY, "pago");
        t.periodos.entregado("2026-12");
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularPorOrigen("PAGO", 7));
        assertNotEquals(Boolean.TRUE, t.movimientos.get(0).getAnulado());
    }

    @Test
    void unIngresoEnEfectivoConLaCajaCerradaSeBloquea() {
        TesoreriaFalsa t = new TesoreriaFalsa(true, new com.varcal.cheermanager.testsupport.MundoFinanciero.CajaFalsa(
                new java.util.HashSet<>(java.util.Set.of(HOY))));
        assertThrows(IllegalStateException.class,
                () -> t.servicio.registrarIngreso("VIAJE_ABONO", 1, 1, new BigDecimal("5000"), HOY, "abono"));
        // por transferencia no pasa por el cierre de efectivo
        assertNotNull(t.servicio.registrarIngreso("VIAJE_ABONO", 2, 2, new BigDecimal("5000"), HOY, "abono"));
    }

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

    // ---- 1.2: egresos, traslados, anulacion y fecha de corte ----

    static TesoreriaService.EgresoRequest egreso(Integer cuenta, String monto, LocalDate fecha) {
        return new TesoreriaService.EgresoRequest(cuenta, new BigDecimal(monto), fecha, "Compra de insumos", " REF-1 ");
    }

    static BigDecimal saldo(TesoreriaFalsa t, String cuenta) {
        return t.servicio.listarCuentas().stream().filter(c -> c.nombre().equals(cuenta)).findFirst().orElseThrow().saldo();
    }

    @Test
    void esperadoEsSaldoInicialMasIngresosMenosEgresos() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        t.servicio.actualizarCuenta(caja, new CuentaRequest("Caja general", "EFECTIVO", new BigDecimal("10000"), null));
        t.servicio.registrarIngreso("PAGO", 1, 1, new BigDecimal("50000"), HOY, "cobro");
        var r = t.servicio.registrarEgreso(egreso(caja, "20000", HOY));
        assertTrue(Fakes.igual("40000", saldo(t, "Caja general"))); // 10.000 + 50.000 - 20.000
        assertNull(r.aviso());
        var mov = r.movimientos().get(0);
        assertEquals("EGRESO", mov.tipo());
        assertEquals("EGRESO", mov.clase());
        assertEquals("REF-1", mov.referencia());
        assertNull(mov.origenId());
    }

    @Test
    void unEgresoQueDejaLaCuentaEnNegativoSeRegistraConAviso() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        var r = t.servicio.registrarEgreso(egreso(t.cuenta("Banco principal").getId(), "5000", HOY));
        assertTrue(Fakes.igual("-5000", saldo(t, "Banco principal")));
        assertTrue(r.aviso().contains("saldo negativo"));
    }

    @Test
    void validacionesDelEgreso() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(null));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(null, "100", HOY)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(caja, "0", HOY)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(caja, "10.123", HOY)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(caja, "100", null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(caja, "100",
                com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(1)))); // futura
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(
                new TesoreriaService.EgresoRequest(caja, new BigDecimal("100"), HOY, "  ", null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(999, "100", HOY)));
        assertTrue(t.movimientos.isEmpty(), "ningun egreso invalido deja movimiento");
    }

    @Test
    void noSeRegistranMovimientosAntesDeLaFechaDeCorteNiEnCuentasDesactivadas() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        t.servicio.actualizarCuenta(caja, new CuentaRequest("Caja general", "EFECTIVO", null, null, LocalDate.of(2026, 11, 15)));
        var e = assertThrows(IllegalArgumentException.class,
                () -> t.servicio.registrarEgreso(egreso(caja, "100", LocalDate.of(2026, 11, 14))));
        assertTrue(e.getMessage().contains("anteriores"));
        t.servicio.registrarEgreso(egreso(caja, "100", LocalDate.of(2026, 11, 15))); // el dia de corte si
        // desactivar (moviendo antes los metodos) y luego intentar un egreso
        Integer banco = t.cuenta("Banco principal").getId();
        t.servicio.asignarMapeo(2, caja);
        t.servicio.asignarMapeo(3, caja);
        t.servicio.actualizarCuenta(banco, new CuentaRequest("Banco principal", "BANCO", null, false));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(egreso(banco, "100", HOY)));
    }

    @Test
    void unTrasladoSonDosMovimientosEnlazadosQueNoCambianElTotal() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        Integer banco = t.cuenta("Banco principal").getId();
        t.servicio.registrarIngreso("PAGO", 1, 1, new BigDecimal("100000"), HOY, "cobro en efectivo");
        var r = t.servicio.registrarTraslado(new TesoreriaService.TrasladoRequest(caja, banco, new BigDecimal("60000"), HOY, "Consignacion"));
        assertEquals(2, r.movimientos().size());
        assertTrue(Fakes.igual("40000", saldo(t, "Caja general")));
        assertTrue(Fakes.igual("60000", saldo(t, "Banco principal")));
        var sale = r.movimientos().get(0);
        var entra = r.movimientos().get(1);
        assertEquals("EGRESO", sale.tipo());
        assertEquals("INGRESO", entra.tipo());
        assertEquals("TRASLADO", sale.clase());
        assertEquals(entra.id(), sale.enlaceId());
        assertEquals(sale.id(), entra.enlaceId());
        // el total de las cuentas no cambia por trasladar
        assertTrue(Fakes.igual("100000", saldo(t, "Caja general").add(saldo(t, "Banco principal"))));
    }

    @Test
    void validacionesDelTraslado() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        Integer banco = t.cuenta("Banco principal").getId();
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarTraslado(
                new TesoreriaService.TrasladoRequest(caja, caja, new BigDecimal("100"), HOY, "mismo")));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarTraslado(
                new TesoreriaService.TrasladoRequest(caja, banco, BigDecimal.ZERO, HOY, "cero")));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarTraslado(
                new TesoreriaService.TrasladoRequest(caja, null, new BigDecimal("100"), HOY, "sin destino")));
        assertTrue(t.movimientos.isEmpty());
    }

    @Test
    void anularUnTrasladoAnulaLasDosPatasYNoSePuedeAnularDosVeces() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        Integer banco = t.cuenta("Banco principal").getId();
        var r = t.servicio.registrarTraslado(new TesoreriaService.TrasladoRequest(caja, banco, new BigDecimal("500"), HOY, "Consignacion"));
        Integer id = r.movimientos().get(1).id(); // se puede anular desde cualquiera de las dos patas
        assertThrows(RuntimeException.class, () -> t.servicio.anularMovimiento(id, "  ")); // exige motivo
        var anulado = t.servicio.anularMovimiento(id, "Se consigno en otra cuenta");
        assertEquals(2, anulado.movimientos().size());
        assertTrue(t.movimientos.stream().allMatch(m -> m.getAnulado() && "Se consigno en otra cuenta".equals(m.getMotivoAnulacion())));
        assertTrue(Fakes.igual("0", saldo(t, "Caja general")));
        assertTrue(Fakes.igual("0", saldo(t, "Banco principal")));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(id, "Otra vez por error"));
    }

    @Test
    void anularUnEgresoDevuelveElSaldoYUnCobroNoSeAnulaDesdeAqui() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        var cobro = t.servicio.registrarIngreso("PAGO", 1, 1, new BigDecimal("1000"), HOY, "cobro");
        var r = t.servicio.registrarEgreso(egreso(caja, "300", HOY));
        t.servicio.anularMovimiento(r.movimientos().get(0).id(), "Digitado dos veces");
        assertTrue(Fakes.igual("1000", saldo(t, "Caja general")));
        var e = assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(cobro.getId(), "Quiero anularlo"));
        assertTrue(e.getMessage().contains("pago"));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.anularMovimiento(12345, "No existe este"));
    }

    @Test
    void conLaCajaCerradaNoSeTocaEfectivoPeroSiUnBanco() {
        var cerrados = new java.util.HashSet<LocalDate>();
        TesoreriaFalsa t = new TesoreriaFalsa(true, new com.varcal.cheermanager.testsupport.MundoFinanciero.CajaFalsa(cerrados));
        Integer caja = t.cuenta("Caja general").getId();
        Integer banco = t.cuenta("Banco principal").getId();
        cerrados.add(HOY);
        assertThrows(IllegalStateException.class, () -> t.servicio.registrarEgreso(egreso(caja, "100", HOY)));
        assertThrows(IllegalStateException.class, () -> t.servicio.registrarTraslado(
                new TesoreriaService.TrasladoRequest(banco, caja, new BigDecimal("100"), HOY, "a la caja")));
        t.servicio.registrarEgreso(egreso(banco, "100", HOY)); // el banco no entra al cierre de caja
        assertEquals(1, t.movimientos.size());
        // y anular un egreso de efectivo de un dia que se cerro despues tambien exige reabrir
        cerrados.clear();
        var e = t.servicio.registrarEgreso(egreso(caja, "50", HOY));
        cerrados.add(HOY);
        assertThrows(IllegalStateException.class, () -> t.servicio.anularMovimiento(e.movimientos().get(0).id(), "Se anula luego"));
    }

    // ---------------- 1.3: tercero y categoria en el egreso ----------------

    private static com.varcal.cheermanager.Models.Gastos.Tercero tercero(TesoreriaFalsa t, int id, boolean activo) {
        var x = new com.varcal.cheermanager.Models.Gastos.Tercero();
        x.setId(id);
        x.setNombre("Proveedor " + id);
        x.setActivo(activo);
        t.terceros.add(x);
        return x;
    }

    private static com.varcal.cheermanager.Models.Gastos.CategoriaGasto categoria(TesoreriaFalsa t, int id, boolean activa) {
        var x = new com.varcal.cheermanager.Models.Gastos.CategoriaGasto();
        x.setId(id);
        x.setNombre("Categoria " + id);
        x.setActiva(activa);
        t.categorias.add(x);
        return x;
    }

    @Test
    void elEgresoGuardaTerceroYCategoriaConSusNombres() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        tercero(t, 7, true);
        categoria(t, 9, true);
        int caja = t.cuenta("Caja general").getId();
        var r = t.servicio.registrarEgreso(new TesoreriaService.EgresoRequest(caja, new BigDecimal("1000"), HOY, "Insumos", null, 7, 9));
        var d = r.movimientos().get(0);
        assertEquals(7, d.terceroId());
        assertEquals("Proveedor 7", d.terceroNombre());
        assertEquals("Categoria 9", d.categoriaNombre());
    }

    @Test
    void terceroOCategoriaDeOtroClubOInactivosSeRechazan() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        tercero(t, 7, false);
        categoria(t, 9, false);
        int caja = t.cuenta("Caja general").getId();
        // id inexistente en este club (en produccion el filtro de tenant lo oculta igual)
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(
                new TesoreriaService.EgresoRequest(caja, new BigDecimal("1000"), HOY, "x", null, 99, null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(
                new TesoreriaService.EgresoRequest(caja, new BigDecimal("1000"), HOY, "x", null, null, 99)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(
                new TesoreriaService.EgresoRequest(caja, new BigDecimal("1000"), HOY, "x", null, 7, null)));
        assertThrows(IllegalArgumentException.class, () -> t.servicio.registrarEgreso(
                new TesoreriaService.EgresoRequest(caja, new BigDecimal("1000"), HOY, "x", null, null, 9)));
        assertTrue(t.movimientos.isEmpty(), "ningun egreso debe quedar guardado");
    }

    @Test
    void unMetodoSinMapeoVaALaCuentaPorDefectoDeSuTipoNoALaPrimeraAlfabetica() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        t.servicio.crearCuenta(new CuentaRequest("Aaa banco", "BANCO", null, true));
        t.mapeos.clear();
        var efectivo = t.servicio.registrarIngreso("PAGO", 1, 1, new BigDecimal("1000"), HOY, "en efectivo");
        var tarjeta = t.servicio.registrarIngreso("PAGO", 2, 3, new BigDecimal("1000"), HOY, "con tarjeta");
        assertEquals(t.cuenta("Caja general").getId(), efectivo.getCuentaId());
        assertEquals(t.cuenta("Aaa banco").getId(), tarjeta.getCuentaId());
    }

    @Test
    void unaCuentaConMovimientosNoCambiaSuSaldoInicialNiSuTipo() {
        TesoreriaFalsa t = new TesoreriaFalsa(true);
        Integer caja = t.cuenta("Caja general").getId();
        t.servicio.registrarIngreso("PAGO", 1, 1, new BigDecimal("5000"), HOY, "cobro");
        var e = assertThrows(IllegalArgumentException.class, () -> t.servicio.actualizarCuenta(caja,
                new CuentaRequest("Caja general", "EFECTIVO", new BigDecimal("99999"), null)));
        assertTrue(e.getMessage().contains("ya tiene movimientos"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> t.servicio.actualizarCuenta(caja,
                new CuentaRequest("Caja general", "BANCO", null, null)));
        // renombrar si se puede
        t.servicio.actualizarCuenta(caja, new CuentaRequest("Caja principal", "EFECTIVO", null, null));
    }
}
