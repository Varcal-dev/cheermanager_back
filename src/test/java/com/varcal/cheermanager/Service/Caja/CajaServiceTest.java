package com.varcal.cheermanager.Service.Caja;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Financiero.CierreCaja;
import com.varcal.cheermanager.Models.Financiero.MetodoPago;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Financiero.CierreCajaRepository;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Inventario.VentaRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** Resumen y cierre de caja con ventas a externos (F0-3). Sin base de datos. */
class CajaServiceTest {

    private static final LocalDate DIA = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().minusDays(1);

    /** Las filas que devolverian las consultas de un dia: [nombre, cantidad, total]. */
    static class Dia {
        final List<Object[]> pagosPorMetodo = new ArrayList<>();
        final List<Object[]> pagosPorTipo = new ArrayList<>();
        final List<Object[]> externas = new ArrayList<>();
        /** Egresos y traslados de efectivo del dia: filas [clase, neto] (neto = ingresos - egresos). */
        final List<Object[]> manuales = new ArrayList<>();
        Object[] pagosAnulados = fila(0L, "0");
        Object[] externasAnuladas = fila(0L, "0");
        CierreCaja cierre;
        final CajaService caja;

        Dia() {
            Repo pagos = new Repo()
                    .on("resumenPagadoPorMetodo", a -> new ArrayList<>(pagosPorMetodo))
                    .on("resumenPagadoPorTipo", a -> new ArrayList<>(pagosPorTipo))
                    .on("resumenPendientes", a -> List.<Object[]>of(fila(0L, "0")))
                    .on("resumenAnulados", a -> List.<Object[]>of(pagosAnulados));
            Repo cierres = new Repo()
                    .on("findByFecha", a -> Optional.ofNullable(cierre))
                    .on("save", a -> cierre = (CierreCaja) a[0]);
            Repo usuarios = new Repo();
            Repo ventas = new Repo()
                    .on("externasPorMetodo", a -> new ArrayList<>(externas))
                    .on("externasAnuladas", a -> List.<Object[]>of(externasAnuladas));
            Repo metodos = new Repo().on("findAll", a -> List.of(metodo(1, "Efectivo"),
                    metodo(2, "Transferencia bancaria"), metodo(3, "Tarjeta de crédito/débito")));
            caja = new CajaService(Fakes.proxy(PagoRepository.class, pagos),
                    Fakes.proxy(CierreCajaRepository.class, cierres), Fakes.proxy(UserRepository.class, usuarios),
                    Fakes.proxy(VentaRepository.class, ventas), Fakes.proxy(MetodoPagoRepository.class, metodos),
                    Fakes.proxy(com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository.class,
                            new Repo().on("netoManualEfectivo", a -> new ArrayList<Object[]>(manuales))));
        }

        /** Un dia con 100.000 en pagos (60.000 en efectivo) y 55.000 en ventas a externos (35.000 en efectivo). */
        Dia conMovimiento() {
            pagosPorMetodo.add(fila("Efectivo", 2L, "60000"));
            pagosPorMetodo.add(fila("PSE", 1L, "40000"));
            pagosPorTipo.add(fila("Mensualidad", 3L, "100000"));
            externas.add(fila("Efectivo", 1L, "30000"));
            externas.add(fila("efectivo", 1L, "5000")); // texto antiguo
            externas.add(fila("Transferencia", 1L, "20000")); // lo que envia la pantalla
            return this;
        }

        CierreCaja cierreGuardado(String estado, boolean incluyeExternas, String total, String efectivo) {
            cierre = new CierreCaja();
            cierre.setFecha(DIA);
            cierre.setEstado(estado);
            cierre.setRevision(1);
            cierre.setIncluyeVentasExternas(incluyeExternas);
            cierre.setTotalPagado(new BigDecimal(total));
            cierre.setEfectivoEsperado(new BigDecimal(efectivo));
            return cierre;
        }
    }

    private static Object[] fila(long cantidad, String total) {
        return new Object[] { cantidad, new BigDecimal(total) };
    }

    private static Object[] fila(String nombre, long cantidad, String total) {
        return new Object[] { nombre, cantidad, new BigDecimal(total) };
    }

    private static MetodoPago metodo(int id, String nombre) {
        MetodoPago m = new MetodoPago();
        m.setId(id);
        m.setMetodo(nombre);
        return m;
    }

    private static CajaService.Linea linea(List<CajaService.Linea> lineas, String nombre) {
        return lineas.stream().filter(l -> l.nombre().equals(nombre)).findFirst()
                .orElseThrow(() -> new AssertionError("Falta la linea " + nombre + " en " + lineas));
    }

    @Test
    void elResumenSumaLasVentasAExternos() {
        CajaService.Resumen r = new Dia().conMovimiento().caja.resumen(DIA);
        assertTrue(Fakes.igual("155000", r.totalPagado()), r.toString());
        assertTrue(Fakes.igual("95000", r.efectivoEsperado()), r.toString());
        assertEquals(List.of("Efectivo", "PSE", "Transferencia bancaria"),
                r.porMetodo().stream().map(CajaService.Linea::nombre).toList());
        assertEquals(4, linea(r.porMetodo(), "Efectivo").cantidad());
        assertEquals(3, linea(r.porTipo(), "Ventas a externos").cantidad());
        assertTrue(Fakes.igual("55000", linea(r.porTipo(), "Ventas a externos").total()));
        assertEquals(0, r.externasFueraDelCierre().signum());
        assertFalse(r.desfaseConCierre());
    }

    @Test
    void elEfectivoEsperadoDescuentaEgresosYSumaTrasladosDeEfectivo() {
        Dia d = new Dia().conMovimiento(); // 95.000 en efectivo cobrado
        d.manuales.add(new Object[] { "EGRESO", new BigDecimal("-20000") });    // salieron 20.000 de la caja
        d.manuales.add(new Object[] { "TRASLADO", new BigDecimal("-30000") });  // se consignaron 30.000 al banco
        CajaService.Resumen r = d.caja.resumen(DIA);
        assertTrue(Fakes.igual("45000", r.efectivoEsperado()), r.toString()); // 95.000 - 20.000 - 30.000
        assertTrue(Fakes.igual("20000", r.egresosEfectivo()));
        assertTrue(Fakes.igual("-30000", r.trasladosEfectivo()));
        assertTrue(Fakes.igual("155000", r.totalPagado()), "lo recaudado no cambia por egresos ni traslados");
    }

    @Test
    void unTrasladoHaciaLaCajaAumentaElEsperadoYSinMovimientosManualesNoCambiaNada() {
        Dia d = new Dia();
        d.pagosPorMetodo.add(fila("Efectivo", 1L, "10000"));
        d.pagosPorTipo.add(fila("Mensualidad", 1L, "10000"));
        assertTrue(Fakes.igual("10000", d.caja.resumen(DIA).efectivoEsperado()));
        d.manuales.add(new Object[] { "TRASLADO", new BigDecimal("5000") }); // del banco a la caja
        CajaService.Resumen r = d.caja.resumen(DIA);
        assertTrue(Fakes.igual("15000", r.efectivoEsperado()));
        assertEquals(0, r.egresosEfectivo().signum());
    }

    @Test
    void sinVentasAExternosNoApareceLaLinea() {
        Dia d = new Dia();
        d.pagosPorMetodo.add(fila("Efectivo", 1L, "1000"));
        d.pagosPorTipo.add(fila("Mensualidad", 1L, "1000"));
        CajaService.Resumen r = d.caja.resumen(DIA);
        assertEquals(1, r.porTipo().size());
        assertTrue(Fakes.igual("1000", r.totalPagado()));
    }

    @Test
    void lasVentasAExternosAnuladasCuentanComoAnuladas() {
        Dia d = new Dia();
        d.pagosAnulados = fila(1L, "10000");
        d.externasAnuladas = fila(2L, "7000");
        CajaService.Resumen r = d.caja.resumen(DIA);
        assertEquals(3, r.anulados());
        assertTrue(Fakes.igual("17000", r.totalAnulado()));
        assertEquals(0, r.totalPagado().signum());
    }

    @Test
    void unCierreAnteriorConservaSusCifrasEInformaLoQueQuedoFuera() {
        Dia d = new Dia().conMovimiento();
        d.externasAnuladas = fila(1L, "9000");
        d.cierreGuardado(CierreCaja.CERRADA, false, "100000", "60000");
        CajaService.Resumen r = d.caja.resumen(DIA);
        assertTrue(Fakes.igual("100000", r.totalPagado()), r.toString());
        assertTrue(Fakes.igual("60000", r.efectivoEsperado()));
        assertEquals(1, r.porTipo().size());
        assertEquals(0, r.anulados());
        assertFalse(r.desfaseConCierre());
        assertTrue(Fakes.igual("55000", r.externasFueraDelCierre()));
        assertTrue(Fakes.igual("35000", r.efectivoFueraDelCierre()));
    }

    @Test
    void unCierreAnteriorCuyosPagosCambiaronSiMarcaDesfase() {
        Dia d = new Dia().conMovimiento();
        d.cierreGuardado(CierreCaja.CERRADA, false, "90000", "60000");
        assertTrue(d.caja.resumen(DIA).desfaseConCierre());
    }

    @Test
    void alReabrirUnCierreAnteriorSeSumanLasVentas() {
        Dia d = new Dia().conMovimiento();
        d.cierreGuardado(CierreCaja.REABIERTA, false, "100000", "60000");
        CajaService.Resumen r = d.caja.resumen(DIA);
        assertTrue(Fakes.igual("155000", r.totalPagado()));
        assertEquals(0, r.externasFueraDelCierre().signum());
    }

    @Test
    void volverACerrarGuardaElCierreConLasVentas() {
        Dia d = new Dia().conMovimiento();
        d.cierreGuardado(CierreCaja.REABIERTA, false, "100000", "60000");
        CajaService.Resumen r = d.caja.cerrar(DIA, new BigDecimal("95000"), null);
        assertTrue(d.cierre.isIncluyeVentasExternas());
        assertEquals(2, d.cierre.getRevision());
        assertTrue(Fakes.igual("155000", d.cierre.getTotalPagado()));
        assertTrue(Fakes.igual("95000", d.cierre.getEfectivoEsperado()));
        assertEquals(0, d.cierre.getDiferencia().signum());
        assertTrue(d.cierre.getDetalleJson().contains("Ventas a externos"), d.cierre.getDetalleJson());
        assertFalse(r.desfaseConCierre());
        assertEquals(0, r.externasFueraDelCierre().signum());
    }

    @Test
    void elPrimerCierreEsperaElEfectivoDeLasVentas() {
        Dia d = new Dia().conMovimiento();
        // contar solo el efectivo de los pagos ya no cuadra: pide una nota
        assertThrows(RuntimeException.class, () -> d.caja.cerrar(DIA, new BigDecimal("60000"), null));
        d.caja.cerrar(DIA, new BigDecimal("95000"), null);
        assertTrue(d.cierre.isIncluyeVentasExternas());
    }

    @Test
    void unCierreNuevoCuyasVentasCambiaronMarcaDesfase() {
        Dia d = new Dia().conMovimiento();
        d.cierreGuardado(CierreCaja.CERRADA, true, "155000", "95000");
        assertFalse(d.caja.resumen(DIA).desfaseConCierre());
        d.externas.clear();
        assertTrue(d.caja.resumen(DIA).desfaseConCierre());
    }

    @Test
    void laGuardiaDeVentasSoloBloqueaUnDiaCerrado() {
        Dia d = new Dia();
        assertDoesNotThrow(() -> d.caja.exigirDiaAbiertoParaVenta(DIA));
        d.cierreGuardado(CierreCaja.REABIERTA, true, "0", "0");
        assertDoesNotThrow(() -> d.caja.exigirDiaAbiertoParaVenta(DIA));
        d.cierre.setEstado(CierreCaja.CERRADA);
        RuntimeException e = assertThrows(RuntimeException.class, () -> d.caja.exigirDiaAbiertoParaVenta(DIA));
        assertTrue(e.getMessage().contains("ventas a externos"), e.getMessage());
        assertTrue(assertThrows(RuntimeException.class, () -> d.caja.exigirDiaAbierto(DIA)).getMessage()
                .contains("pagos"));
    }
}
