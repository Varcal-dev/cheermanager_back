package com.varcal.cheermanager.Service.Gastos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.PagoAplicacion;
import com.varcal.cheermanager.Models.Gastos.PagoTercero;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Gastos.GastoService.*;
import com.varcal.cheermanager.repository.Gastos.*;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.TesoreriaFalsa;

class GastoServiceTest {
    static final LocalDate EMISION = LocalDate.of(2026, 11, 20);
    static final LocalDate LEJOS = LocalDate.of(2099, 1, 1);
    static final LocalDate PASADO = LocalDate.of(2020, 1, 1);
    static final LocalDate PAGO = LocalDate.of(2026, 12, 1);

    final List<Obligacion> obls = new ArrayList<>();
    final List<PagoTercero> pagos = new ArrayList<>();
    final List<PagoAplicacion> aps = new ArrayList<>();
    final List<Tercero> terceros = new ArrayList<>();
    final List<CategoriaGasto> cats = new ArrayList<>();
    final Repo oblRepoFake = new Repo();
    int seq = 1;
    TesoreriaFalsa tes;
    final com.varcal.cheermanager.testsupport.CentrosFalsos centros = new com.varcal.cheermanager.testsupport.CentrosFalsos();
    GastoService s;
    Integer caja;

    BigDecimal aplicadoObl(Object id) {
        return aps.stream().filter(a -> !a.getAnulada() && a.getObligacionId().equals(id)).map(PagoAplicacion::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    BigDecimal aplicadoPago(Object id) {
        return aps.stream().filter(a -> !a.getAnulada() && a.getPagoId().equals(id)).map(PagoAplicacion::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @BeforeEach
    void preparar() {
        tes = new TesoreriaFalsa(true);
        caja = tes.cuenta("Caja general").getId();
        var terceroRepo = Fakes.proxy(TerceroRepository.class, new Repo()
                .on("findById", a -> terceros.stream().filter(t -> t.getId().equals(a[0])).findFirst()));
        var catRepo = Fakes.proxy(CategoriaGastoRepository.class, new Repo()
                .on("findById", a -> cats.stream().filter(t -> t.getId().equals(a[0])).findFirst()));
        oblRepoFake
                .on("save", a -> { Obligacion o = (Obligacion) a[0]; if (o.getId() == null) { o.setId(seq++); obls.add(o); } return o; })
                .on("findById", a -> obls.stream().filter(o -> o.getId().equals(a[0])).findFirst())
                .on("findByIdForUpdate", a -> obls.stream().filter(o -> o.getId().equals(a[0])).findFirst())
                .on("vigentesDeTercero", a -> obls.stream().filter(o -> o.getTerceroId().equals(a[0]) && !o.getAnulada()).toList());
        var pagoRepo = Fakes.proxy(PagoTerceroRepository.class, new Repo()
                .on("save", a -> { PagoTercero p = (PagoTercero) a[0]; if (p.getId() == null) { p.setId(seq++); pagos.add(p); } return p; })
                .on("findByIdForUpdate", a -> pagos.stream().filter(p -> p.getId().equals(a[0])).findFirst())
                .on("findByTerceroIdAndAnuladoFalse", a -> pagos.stream().filter(p -> p.getTerceroId().equals(a[0]) && !p.getAnulado()).toList())
                .on("findByTerceroIdOrderByFechaDescIdDesc", a -> pagos.stream().filter(p -> p.getTerceroId().equals(a[0])).toList()));
        var apRepo = Fakes.proxy(PagoAplicacionRepository.class, new Repo()
                .on("save", a -> { PagoAplicacion x = (PagoAplicacion) a[0]; if (x.getId() == null) { x.setId(seq++); aps.add(x); } return x; })
                .on("findByPagoId", a -> aps.stream().filter(x -> x.getPagoId().equals(a[0])).toList())
                .on("aplicadoAObligacion", a -> aplicadoObl(a[0]))
                .on("aplicadoDePago", a -> aplicadoPago(a[0])));
        s = new GastoService(Fakes.proxy(ObligacionRepository.class, oblRepoFake), pagoRepo, apRepo, terceroRepo, catRepo, tes.servicio, tes.periodos.servicio, centros.servicio);
        Tercero t = new Tercero();
        t.setId(100);
        t.setNombre("Papelería Central");
        t.setActivo(true);
        t.setFactura(true);
        terceros.add(t);
        CategoriaGasto c = new CategoriaGasto();
        c.setId(200);
        c.setNombre("Material");
        c.setActiva(true);
        cats.add(c);
    }

    ObligacionRequest gasto(String subtotal, String iva, String ret, LocalDate vence, PagarAhora pa) {
        return new ObligacionRequest(100, 200, "Compra de colchonetas", EMISION, vence, new BigDecimal(subtotal),
                new BigDecimal(iva), new BigDecimal(ret), "RECIBO", "R-1", null, pa);
    }

    ObligacionDTO crear(String subtotal) {
        return s.crear(gasto(subtotal, "0", "0", LEJOS, null)).obligacion();
    }

    PagoRequest pago(String monto, Integer obligacionId, String aplicado) {
        return new PagoRequest(100, caja, PAGO, new BigDecimal(monto), "Transf. 1",
                obligacionId == null ? List.of() : List.of(new AplicacionRequest(obligacionId, new BigDecimal(aplicado))));
    }

    // ---------------- Obligaciones ----------------

    @Test
    void totalEsSubtotalMasIvaMenosRetenciones() {
        var o = s.crear(gasto("100000", "19000", "4000", LEJOS, null)).obligacion();
        assertEquals(0, new BigDecimal("115000").compareTo(o.total()));
        assertEquals("PENDIENTE", o.estado());
        assertEquals(0, o.saldo().compareTo(o.total()));
    }

    @Test
    void validacionesDelGasto() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(gasto("0", "0", "0", LEJOS, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(gasto("1000", "0", "1000", LEJOS, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(gasto("1000.555", "0", "0", LEJOS, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(gasto("1000", "0", "0", EMISION.minusDays(1), null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new ObligacionRequest(999, null, "Compra", EMISION, LEJOS,
                new BigDecimal("1000"), null, null, "RECIBO", null, null, null)));
        terceros.get(0).setActivo(false);
        assertThrows(IllegalArgumentException.class, () -> s.crear(gasto("1000", "0", "0", LEJOS, null)));
    }

    @Test
    void facturaElectronicaExigeNumeroYCufe() {
        var sinCufe = new ObligacionRequest(100, null, "Compra", EMISION, LEJOS, new BigDecimal("1000"), null, null,
                "FACTURA_ELECTRONICA", "FE-1", null, null);
        assertThrows(IllegalArgumentException.class, () -> s.crear(sinCufe));
        var ok = new ObligacionRequest(100, null, "Compra", EMISION, LEJOS, new BigDecimal("1000"), null, null,
                "FACTURA_ELECTRONICA", "FE-1", "a".repeat(96), null);
        assertEquals("FACTURA_ELECTRONICA", s.crear(ok).obligacion().tipoSoporte());
    }

    @Test
    void sinSoporteYCompraANoFacturadorQuedanAdvertidos() {
        var sin = new ObligacionRequest(100, null, "Compra", EMISION, LEJOS, new BigDecimal("1000"), null, null, "SIN_SOPORTE", null, null, null);
        assertEquals("Gasto sin soporte", s.crear(sin).obligacion().advertencia());
        terceros.get(0).setFactura(false);
        assertNotNull(crear("1000").advertencia());
    }

    @Test
    void estadoSeCalculaDelosPagos() {
        var o = crear("100000");
        s.pagar(pago("40000", o.id(), "40000"));
        assertEquals("PARCIAL", s.obtener(o.id()).estado());
        s.pagar(pago("60000", o.id(), "60000"));
        var pagada = s.obtener(o.id());
        assertEquals("PAGADA", pagada.estado());
        assertEquals(0, pagada.saldo().signum());
        var vencida = s.crear(gasto("5000", "0", "0", PASADO.plusDays(0).isBefore(EMISION) ? EMISION : PASADO, null)).obligacion();
        assertEquals("VENCIDA", vencida.estado());
    }

    // ---------------- Pagos ----------------

    @Test
    void pagarGeneraUnSoloEgresoEnElLibroConOrigenYTercero() {
        var o = crear("50000");
        var r = s.pagar(pago("50000", o.id(), "50000"));
        var mov = tes.movimientoDe(MovimientoDinero.ORIGEN_PAGO_TERCERO, r.pago().id()).orElseThrow();
        assertEquals(MovimientoDinero.EGRESO, mov.getTipo());
        assertEquals(MovimientoDinero.CLASE_EGRESO, mov.getClase());
        assertEquals(100, mov.getTerceroId());
        assertEquals(200, mov.getCategoriaId());
        assertEquals(1, tes.movimientos.stream().filter(m -> MovimientoDinero.ORIGEN_PAGO_TERCERO.equals(m.getOrigenTipo())).count());
    }

    @Test
    void noSePuedePagarMasQueElSaldo() {
        var o = crear("100000");
        s.pagar(pago("70000", o.id(), "70000"));
        var ex = assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("40000", o.id(), "40000")));
        assertTrue(ex.getMessage().contains("más que el saldo"));
        assertEquals(0, new BigDecimal("30000").compareTo(s.obtener(o.id()).saldo()));
        assertEquals(1, tes.movimientos.size(), "el pago rechazado no debe dejar movimiento");
    }

    @Test
    void pagarBloqueaLaObligacionAntesDeLeerSuSaldo() {
        var o = crear("100000");
        s.pagar(pago("10000", o.id(), "10000"));
        assertTrue(oblRepoFake.veces("findByIdForUpdate") >= 1, "debe usar el bloqueo pesimista para serializar pagos simultáneos");
    }

    @Test
    void unPagoPuedeCubrirVariosGastos() {
        var a = crear("30000");
        var b = crear("20000");
        var r = s.pagar(new PagoRequest(100, caja, PAGO, new BigDecimal("50000"), null,
                List.of(new AplicacionRequest(a.id(), new BigDecimal("30000")), new AplicacionRequest(b.id(), new BigDecimal("20000")))));
        assertEquals("PAGO", r.pago().tipo());
        assertEquals("PAGADA", s.obtener(a.id()).estado());
        assertEquals("PAGADA", s.obtener(b.id()).estado());
        assertEquals(0, r.pago().disponible().signum());
    }

    @Test
    void noSeAplicaALaObligacionDeOtroTerceroNiAnuladaNiAjena() {
        Tercero otro = new Tercero();
        otro.setId(101);
        otro.setNombre("Otro");
        otro.setActivo(true);
        terceros.add(otro);
        var deOtro = s.crear(new ObligacionRequest(101, null, "Compra otro", EMISION, LEJOS, new BigDecimal("1000"), null, null, "RECIBO", null, null, null)).obligacion();
        assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("1000", deOtro.id(), "1000")));
        var anulada = crear("1000");
        s.anular(anulada.id(), "Duplicado por error");
        assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("1000", anulada.id(), "1000")));
        assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("1000", 9999, "1000")));
    }

    @Test
    void loAplicadoNoPuedeSuperarElMontoDelPago() {
        var o = crear("100000");
        assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("10000", o.id(), "20000")));
    }

    // ---------------- Anticipos ----------------

    @Test
    void anticipoQuedaComoSaldoAFavorYSeAplicaDespues() {
        var r = s.pagar(pago("80000", null, "0"));
        assertEquals("ANTICIPO", r.pago().tipo());
        assertEquals(0, new BigDecimal("80000").compareTo(s.saldoTercero(100).saldoAFavor()));
        var o = crear("50000");
        assertEquals(0, new BigDecimal("50000").compareTo(s.saldoTercero(100).porPagar()));
        s.aplicar(r.pago().id(), List.of(new AplicacionRequest(o.id(), new BigDecimal("50000"))));
        assertEquals("PAGADA", s.obtener(o.id()).estado());
        assertEquals(0, new BigDecimal("30000").compareTo(s.saldoTercero(100).saldoAFavor()));
        assertEquals(0, s.saldoTercero(100).porPagar().signum());
        assertEquals(1, tes.movimientos.size(), "aplicar un anticipo no mueve dinero otra vez");
    }

    @Test
    void noSeAplicaMasDelDisponibleDelAnticipo() {
        var r = s.pagar(pago("10000", null, "0"));
        var o = crear("50000");
        assertThrows(IllegalArgumentException.class, () -> s.aplicar(r.pago().id(), List.of(new AplicacionRequest(o.id(), new BigDecimal("20000")))));
    }

    // ---------------- Anulaciones ----------------

    @Test
    void anularPagoRevierteSaldoYMovimiento() {
        var o = crear("100000");
        var r = s.pagar(pago("100000", o.id(), "100000"));
        s.anularPago(r.pago().id(), "Transferencia devuelta");
        assertEquals("PENDIENTE", s.obtener(o.id()).estado());
        assertTrue(tes.movimientoDe(MovimientoDinero.ORIGEN_PAGO_TERCERO, r.pago().id()).orElseThrow().getAnulado());
        assertThrows(IllegalArgumentException.class, () -> s.anularPago(r.pago().id(), "Otra vez por error"));
        // el saldo vuelve a poder pagarse
        assertDoesNotThrow(() -> s.pagar(pago("100000", o.id(), "100000")));
    }

    @Test
    void noSeAnulaUnGastoConPagosAplicadosHastaAnularLosPagos() {
        var o = crear("100000");
        var r = s.pagar(pago("10000", o.id(), "10000"));
        assertThrows(IllegalArgumentException.class, () -> s.anular(o.id(), "Gasto equivocado"));
        s.anularPago(r.pago().id(), "Pago equivocado");
        var anulada = s.anular(o.id(), "Gasto equivocado");
        assertTrue(anulada.anulada());
        assertEquals("ANULADA", anulada.estado());
        assertThrows(RuntimeException.class, () -> s.anular(o.id(), "  "));
    }

    @Test
    void elPagoATerceroNoSeAnulaDesdeTesoreria() {
        var o = crear("100000");
        var r = s.pagar(pago("10000", o.id(), "10000"));
        var mov = tes.movimientoDe(MovimientoDinero.ORIGEN_PAGO_TERCERO, r.pago().id()).orElseThrow();
        var ex = assertThrows(IllegalArgumentException.class, () -> tes.servicio.anularMovimiento(mov.getId(), "Quiero anularlo"));
        assertTrue(ex.getMessage().contains("desde Gastos"));
    }

    // ---------------- Pagar ahora ----------------

    @Test
    void registrarYPagarAhoraCreaGastoYPagoEnUnPaso() {
        var r = s.crear(gasto("30000", "0", "0", LEJOS, new PagarAhora(caja, PAGO, "Efectivo caja")));
        assertEquals("PAGADA", r.obligacion().estado());
        assertNotNull(r.pago());
        assertEquals(0, new BigDecimal("30000").compareTo(r.pago().monto()));
        assertEquals(1, tes.movimientos.size());
    }

    @Test
    void siFallaElPagoAhoraNoQuedaMovimiento() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(gasto("30000", "0", "0", LEJOS, new PagarAhora(99999, PAGO, null))));
        assertTrue(tes.movimientos.isEmpty());
    }

    @Test
    void sePuedePagarLoQueYaSeDebeAunqueElTerceroSeDesactive() {
        var o = crear("10000");
        terceros.get(0).setActivo(false);
        assertDoesNotThrow(() -> s.pagar(pago("10000", o.id(), "10000")));
    }

    // ---------------- Aprobacion (F1 1.5) ----------------

    ObligacionDTO pendiente(String subtotal) {
        var o = crear(subtotal);
        obls.stream().filter(x -> x.getId().equals(o.id())).findFirst().get().setEstadoAprobacion(Obligacion.PENDIENTE);
        return o;
    }

    @Test
    void gastoPendienteNoSePuedePagarHastaAprobarse() {
        var o = pendiente("50000");
        assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("50000", o.id(), "50000")));
        s.aprobar(o.id(), null);
        assertDoesNotThrow(() -> s.pagar(pago("50000", o.id(), "50000")));
    }

    @Test
    void aprobarPuedeAjustarElValorMientrasEstaPendiente() {
        var o = pendiente("50000");
        var r = s.aprobar(o.id(), new Ajuste(new BigDecimal("80000"), new BigDecimal("15200"), new BigDecimal("2000")));
        assertEquals(0, new BigDecimal("93200").compareTo(r.total()));
        assertEquals("APROBADA", r.estadoAprobacion());
        // ya aprobado: el valor queda fijo y no se aprueba dos veces
        assertThrows(IllegalArgumentException.class, () -> s.aprobar(o.id(), null));
    }

    @Test
    void rechazarAnulaElGastoYExigeMotivo() {
        var o = pendiente("50000");
        assertThrows(RuntimeException.class, () -> s.rechazar(o.id(), " "));
        var r = s.rechazar(o.id(), "No corresponde este mes");
        assertEquals("RECHAZADA", r.estado());
        assertThrows(IllegalArgumentException.class, () -> s.aprobar(o.id(), null));
        assertThrows(IllegalArgumentException.class, () -> s.rechazar(o.id(), "Otra vez"));
    }

    @Test
    void estadoDeUnGastoPendienteEsPorAprobar() {
        assertEquals("POR_APROBAR", s.obtener(pendiente("1000").id()).estado());
    }

    @Test
    void ajusteInvalidoNoDejaAprobadoElGasto() {
        var o = pendiente("50000");
        assertThrows(IllegalArgumentException.class, () -> s.aprobar(o.id(), new Ajuste(new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("5000"))));
    }

    // ---------------- Mes entregado al contador (F1 1.7) ----------------

    @Test
    void enUnMesEntregadoNoSeCreaNiSeAnulaNiSeApruebaNiSePagaNiSeAnulaUnPago() {
        var abierto = crear("50000");           // emision 2026-11-20
        var pend = pendiente("30000");
        var pagado = s.pagar(pago("10000", abierto.id(), "10000")); // pago 2026-12-01
        tes.periodos.entregado("2026-11");
        assertThrows(IllegalArgumentException.class, () -> crear("1000"));
        assertThrows(IllegalArgumentException.class, () -> s.anular(abierto.id(), "Error de digitación"));
        assertThrows(IllegalArgumentException.class, () -> s.aprobar(pend.id(), null));
        assertThrows(IllegalArgumentException.class, () -> s.rechazar(pend.id(), "No corresponde"));
        // los pagos son de diciembre: siguen permitidos mientras diciembre este abierto
        assertDoesNotThrow(() -> s.pagar(pago("5000", abierto.id(), "5000")));
        tes.periodos.entregado("2026-12");
        var ex = assertThrows(IllegalArgumentException.class, () -> s.pagar(pago("1000", abierto.id(), "1000")));
        assertTrue(ex.getMessage().contains("entregado al contador"));
        assertThrows(IllegalArgumentException.class, () -> s.anularPago(pagado.pago().id(), "Pago duplicado"));
    }

    @Test
    void aplicarUnAnticipoDeHoyAUnGastoDeUnMesEntregadoEstaPermitido() {
        // Decision documentada en GastoService.aplicar: aplicar es una operacion de hoy, como pagar un gasto viejo.
        var anticipo = s.pagar(pago("80000", null, "0"));          // pago 2026-12-01
        var o = crear("50000");                                    // emision 2026-11-20
        tes.periodos.entregado("2026-11");
        assertDoesNotThrow(() -> s.aplicar(anticipo.pago().id(), List.of(new AplicacionRequest(o.id(), new BigDecimal("50000")))));
        assertEquals("PAGADA", s.obtener(o.id()).estado());
    }

    @Test
    void alReabrirElMesVuelveAFuncionar() {
        tes.periodos.entregado("2026-11");
        assertThrows(IllegalArgumentException.class, () -> crear("1000"));
        tes.periodos.filas.get(0).setEstado("ABIERTO");
        assertDoesNotThrow(() -> crear("1000"));
    }

    // ---------------- Reparto por centros de costo (F2 2.1) ----------------

    static CentroCostoService.LineaRequest pct(Integer c, String p) { return new CentroCostoService.LineaRequest(c, new BigDecimal(p), null); }
    static CentroCostoService.LineaRequest val(Integer c, String v) { return new CentroCostoService.LineaRequest(c, null, new BigDecimal(v)); }

    BigDecimal sumaValores() {
        return centros.distribuciones.stream().map(d -> d.getValor()).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void elRepartoPorPorcentajeSumaExactamenteElTotalDelGasto() {
        Integer a = centros.centro("Grupo A"), b = centros.centro("Grupo B"), c = centros.centro("Administración general");
        var g = crear("100001");   // 100001 / 3 no es exacto
        var r = s.repartir(g.id(), List.of(pct(a, "33.3333"), pct(b, "33.3333"), pct(c, "33.3334")));
        assertEquals(3, r.lineas().size());
        assertEquals(0, g.total().compareTo(sumaValores()));
        assertEquals(0, r.sinAsignar().signum());
    }

    @Test
    void elRepartoPorValorDebeSumarElTotal() {
        Integer a = centros.centro("Grupo A"), b = centros.centro("Grupo B");
        var g = crear("100000");
        var ex = assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(val(a, "60000"), val(b, "30000"))));
        assertTrue(ex.getMessage().contains("suma 90000"));
        assertTrue(centros.distribuciones.isEmpty(), "un reparto invalido no deja nada guardado");
        s.repartir(g.id(), List.of(val(a, "60000"), val(b, "40000")));
        assertEquals(0, new BigDecimal("100000").compareTo(sumaValores()));
    }

    @Test
    void losPorcentajesDebenSumar100YNoSePuedeMezclarModos() {
        Integer a = centros.centro("Grupo A"), b = centros.centro("Grupo B");
        var g = crear("100000");
        assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(a, "60"), pct(b, "30"))));
        assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(a, "60"), val(b, "40000"))));
        assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(a, "50"), pct(a, "50"))));
        assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(new CentroCostoService.LineaRequest(a, new BigDecimal("50"), new BigDecimal("1")), pct(b, "50"))));
        assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(999, "100"))));
    }

    @Test
    void unCentroInactivoNoRecibeRepartos() {
        Integer a = centros.centro("Grupo A");
        centros.servicio.actualizar(a, new CentroCostoService.CentroRequest("Grupo A", "OTRO", null, null, false));
        var g = crear("1000");
        var ex = assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(a, "100"))));
        assertTrue(ex.getMessage().contains("inactivo"));
    }

    @Test
    void sePuedeRepartirAlCrearYQuitarElRepartoDejaElGastoSinAsignar() {
        Integer a = centros.centro("Grupo A");
        var req = new ObligacionRequest(100, 200, "Compra de colchonetas", EMISION, EMISION.plusDays(10), new BigDecimal("50000"), null, null,
                "RECIBO", null, null, null, List.of(pct(a, "100")));
        var g = s.crear(req).obligacion();
        assertEquals(1, s.reparto(g.id()).lineas().size());
        s.repartir(g.id(), List.of());
        var r = s.reparto(g.id());
        assertTrue(r.lineas().isEmpty());
        assertEquals(0, g.total().compareTo(r.sinAsignar()));
    }

    @Test
    void siElRepartoDeLaCreacionFallaElGastoNoSeQueda() {
        var req = new ObligacionRequest(100, 200, "Compra de colchonetas", EMISION, EMISION.plusDays(10), new BigDecimal("50000"), null, null,
                "RECIBO", null, null, null, List.of(pct(999, "100")));
        assertThrows(IllegalArgumentException.class, () -> s.crear(req));
    }

    @Test
    void unGastoAnuladoOEnMesEntregadoNoSeReparte() {
        Integer a = centros.centro("Grupo A");
        var g = crear("1000");
        tes.periodos.entregado("2026-11");
        assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(a, "100"))));
        tes.periodos.filas.get(0).setEstado("ABIERTO");
        s.anular(g.id(), "Error de digitación");
        var ex = assertThrows(IllegalArgumentException.class, () -> s.repartir(g.id(), List.of(pct(a, "100"))));
        assertTrue(ex.getMessage().contains("anulado"));
    }

    @Test
    void alAjustarElValorAlAprobarElRepartoSeReescalaYSigueSumandoElTotal() {
        Integer a = centros.centro("Grupo A"), b = centros.centro("Grupo B");
        var g = crear("100000");
        s.repartir(g.id(), List.of(pct(a, "70"), pct(b, "30")));
        // simula el gasto pendiente de una plantilla
        obls.stream().filter(o -> o.getId().equals(g.id())).findFirst().get().setEstadoAprobacion("PENDIENTE");
        var ap = s.aprobar(g.id(), new GastoService.Ajuste(new BigDecimal("123457"), BigDecimal.ZERO, BigDecimal.ZERO));
        assertEquals(0, ap.total().compareTo(sumaValores()));
    }
}
