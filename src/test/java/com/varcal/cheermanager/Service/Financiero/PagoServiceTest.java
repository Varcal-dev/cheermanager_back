package com.varcal.cheermanager.Service.Financiero;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Financiero.PagoDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoResponseDTO;
import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.Pago;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.MundoFinanciero;

/** Reglas de dinero de PagoService: abonos, sobrepago, anulaciones y caja cerrada. Sin base de datos. */
class PagoServiceTest {

    static PagoDTO dto(Integer facturaId, String monto, String estado, LocalDate fecha) {
        PagoDTO d = new PagoDTO();
        d.setFacturaId(facturaId);
        d.setTipoPagoId(1);
        d.setMetodoPagoId(1);
        d.setMonto(monto == null ? null : new BigDecimal(monto));
        d.setEstado(estado);
        d.setFecha(fecha);
        return d;
    }

    @Test
    void abonoParcialDejaSaldoYLuegoElPagoCompletoLoCierra() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO r1 = w.pagoService.registrarPago(dto(f.getId(), "40000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertTrue(Fakes.igual("60000", r1.getSaldoPendienteFactura()));
        PagoResponseDTO r2 = w.pagoService.registrarPago(dto(f.getId(), "60000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertTrue(Fakes.igual("0", r2.getSaldoPendienteFactura()));
        assertTrue(Fakes.igual("0", w.pagoService.calcularSaldoPendiente(f.getId())));
        assertEquals("PAGADA", w.facturaService.toResponseDTO(f).getEstadoCuenta());
    }

    @Test
    void sobrepagoSeRechazaYNoGuardaNada() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        w.pagoService.registrarPago(dto(f.getId(), "70000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> w.pagoService.registrarPago(dto(f.getId(), "30000.01", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertTrue(e.getMessage().contains("excede"));
        assertEquals(1, w.pagos.size());
    }

    @Test
    void unPagoPendienteNoDescuentaSaldoNiCuentaParaSobrepago() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        w.pagoService.registrarPago(dto(f.getId(), "100000", "Pendiente", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertTrue(Fakes.igual("100000", w.pagoService.calcularSaldoPendiente(f.getId())));
        // y todavia se puede pagar completo
        w.pagoService.registrarPago(dto(f.getId(), "100000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertTrue(Fakes.igual("0", w.pagoService.calcularSaldoPendiente(f.getId())));
    }

    @Test
    void marcarPendienteComoPagadoRevisaElSobrepago() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO pendiente = w.pagoService.registrarPago(dto(f.getId(), "80000", "Pendiente", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        w.pagoService.registrarPago(dto(f.getId(), "50000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        // 50000 + 80000 > 100000: no se puede confirmar el pendiente
        assertThrows(RuntimeException.class, () -> w.pagoService.actualizarEstado(pendiente.getId(), "Pagado"));
        assertEquals(EstadoPago.Pendiente, w.pagos.get(0).getEstado());
    }

    @Test
    void validacionesBasicasDelPago() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), null, "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "0", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "-10", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "10", "Inventado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "10", null, com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "10", "Pagado", null)));
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(999, "10", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        // "Anulado" no se registra directo: se anula con motivo
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "10", "Anulado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertEquals(0, w.pagos.size());
    }

    @Test
    void unaFacturaAnuladaNoAdmitePagos() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        f.setAnulada(true);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> w.pagoService.registrarPago(dto(f.getId(), "10000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
        assertTrue(e.getMessage().contains("anulada"));
        assertEquals(0, w.pagos.size());
    }

    @Test
    void anularUnPagoLiberaElSaldoYQuedaConMotivo() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO p = w.pagoService.registrarPago(dto(f.getId(), "100000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        PagoResponseDTO anulado = w.pagoService.anular(p.getId(), "Error de digitacion");
        assertEquals("Anulado", anulado.getEstado());
        assertEquals("Error de digitacion", anulado.getMotivoAnulacion());
        assertNotNull(anulado.getFechaAnulacion());
        assertTrue(Fakes.igual("100000", w.pagoService.calcularSaldoPendiente(f.getId())));
        // el pago sigue existiendo (no se borra)
        assertEquals(1, w.pagos.size());
    }

    @Test
    void anularExigeMotivoYNoSePuedeAnularDosVecesNiReactivar() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO p = w.pagoService.registrarPago(dto(f.getId(), "50000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertThrows(RuntimeException.class, () -> w.pagoService.anular(p.getId(), "  "));
        assertThrows(RuntimeException.class, () -> w.pagoService.anular(p.getId(), "ab"));
        assertEquals(EstadoPago.Pagado, w.pagos.get(0).getEstado());
        w.pagoService.anular(p.getId(), "Motivo valido");
        assertThrows(RuntimeException.class, () -> w.pagoService.anular(p.getId(), "Motivo valido"));
        assertThrows(RuntimeException.class, () -> w.pagoService.actualizarEstado(p.getId(), "Pagado"));
        assertThrows(RuntimeException.class, () -> w.pagoService.actualizarEstado(p.getId(), "Anulado"));
    }

    @Test
    void conLaCajaCerradaNoSeRegistraConfirmaNiAnulaUnPagoPagado() {
        MundoFinanciero w = new MundoFinanciero();
        LocalDate ayer = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().minusDays(1);
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        // pago ya confirmado ayer, y luego se cierra la caja de ayer
        Pago pagado = w.pagoDirecto(f, "30000", EstadoPago.Pagado, ayer);
        Pago pendiente = w.pagoDirecto(f, "20000", EstadoPago.Pendiente, ayer);
        w.diasCerrados.add(ayer);

        assertThrows(IllegalStateException.class, () -> w.pagoService.registrarPago(dto(f.getId(), "10000", "Pagado", ayer)));
        assertThrows(IllegalStateException.class, () -> w.pagoService.anular(pagado.getId(), "Correccion tardia"));
        assertThrows(IllegalStateException.class, () -> w.pagoService.actualizarEstado(pendiente.getId(), "Pagado"));
        assertEquals(EstadoPago.Pagado, pagado.getEstado());
        assertEquals(EstadoPago.Pendiente, pendiente.getEstado());
        assertEquals(2, w.pagos.size());
    }

    @Test
    void unPagoConfirmadoNoVuelveAPendienteNiAVencidoAunqueLaCajaEsteAbierta() {
        MundoFinanciero w = new MundoFinanciero();
        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        Factura f = w.factura(1, "100000", hoy.plusDays(5));
        PagoResponseDTO p = w.pagoService.registrarPago(dto(f.getId(), "40000", "Pagado", hoy));

        for (String destino : new String[] { "Pendiente", "Vencido" }) {
            RuntimeException e = assertThrows(RuntimeException.class,
                    () -> w.pagoService.actualizarEstado(p.getId(), destino));
            assertTrue(e.getMessage().contains("Anulalo"), e.getMessage());
        }
        assertEquals(EstadoPago.Pagado, w.pagos.get(0).getEstado());
        assertTrue(Fakes.igual("60000", w.pagoService.calcularSaldoPendiente(f.getId())));
        // la salida correcta sigue disponible: anular con motivo
        assertEquals("Anulado", w.pagoService.anular(p.getId(), "Confirmado por error").getEstado());
    }

    @Test
    void unPagoSinConfirmarSePuedeMoverEntrePendienteYVencidoYConfirmar() {
        MundoFinanciero w = new MundoFinanciero();
        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        Factura f = w.factura(1, "100000", hoy.plusDays(5));
        PagoResponseDTO p = w.pagoService.registrarPago(dto(f.getId(), "40000", "Pendiente", hoy));

        assertEquals("Vencido", w.pagoService.actualizarEstado(p.getId(), "Vencido").getEstado());
        assertEquals("Pendiente", w.pagoService.actualizarEstado(p.getId(), "Pendiente").getEstado());
        PagoResponseDTO confirmado = w.pagoService.actualizarEstado(p.getId(), "Pagado");
        assertEquals("Pagado", confirmado.getEstado());
        assertTrue(Fakes.igual("60000", confirmado.getSaldoPendienteFactura()));
        // confirmarlo dos veces (doble clic) no es un error ni cuenta el dinero dos veces
        assertTrue(Fakes.igual("60000",
                w.pagoService.actualizarEstado(p.getId(), "Pagado").getSaldoPendienteFactura()));
    }

    @Test
    void conLaCajaCerradaSiSePuedeRegistrarUnPendienteOAnularUnPendiente() {
        // Pendiente/Vencido no son dinero recibido: no afectan el cuadre de caja.
        MundoFinanciero w = new MundoFinanciero();
        LocalDate ayer = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().minusDays(1);
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        w.diasCerrados.add(ayer);
        PagoResponseDTO p = w.pagoService.registrarPago(dto(f.getId(), "10000", "Pendiente", ayer));
        PagoResponseDTO a = w.pagoService.anular(p.getId(), "Ya no aplica");
        assertEquals("Anulado", a.getEstado());
    }

    @Test
    void elPagoPagadoDeHoyFuncionaConOtroDiaCerrado() {
        MundoFinanciero w = new MundoFinanciero();
        w.diasCerrados.add(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().minusDays(1));
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO r = w.pagoService.registrarPago(dto(f.getId(), "100000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertEquals("Pagado", r.getEstado());
    }

    @Test
    void laReferenciaDelComprobanteSeLimpiaYSeRecortaA100() {
        assertNull(PagoService.recortarReferencia(null));
        assertNull(PagoService.recortarReferencia("   "));
        assertEquals("ABC123", PagoService.recortarReferencia("  ABC123 "));
        assertEquals(100, PagoService.recortarReferencia("x".repeat(150)).length());

        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoDTO d = dto(f.getId(), "1000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        d.setReferencia("  NEQUI-998 ");
        w.pagoService.registrarPago(d);
        assertEquals("NEQUI-998", w.pagos.get(0).getReferencia());
    }

    // ---------- F0-2: un pago conciliado no se anula ----------

    private static Pago pagoConciliado(MundoFinanciero w, Factura f, String monto, EstadoPago estado) {
        Pago p = w.pagoDirecto(f, monto, estado, com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        p.getMetodoPago().setMetodo("Transferencia bancaria");
        p.setReferencia("TRX-1");
        p.setConciliadoEn(java.time.LocalDateTime.now());
        p.setConciliadoPorUsuarioId(7);
        return p;
    }

    @Test
    void unPagoConciliadoNoSeAnulaYElMensajeDiceQueHacer() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        Pago p = pagoConciliado(w, f, "60000", EstadoPago.Pagado);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> w.pagoService.anular(p.getId(), "Cobro duplicado"));
        assertTrue(e.getMessage().contains("conciliado"), e.getMessage());
        assertTrue(e.getMessage().contains(f.getNumeroFactura()), e.getMessage());
        assertTrue(e.getMessage().contains("conciliar pagos"), e.getMessage());
        // nada cambia
        assertEquals(EstadoPago.Pagado, p.getEstado());
        assertNull(p.getMotivoAnulacion());
        assertNull(p.getFechaAnulacion());
        assertNotNull(p.getConciliadoEn());
        assertTrue(Fakes.igual("40000", w.pagoService.calcularSaldoPendiente(f.getId())));
    }

    @Test
    void unaMarcaAntiguaEnUnPagoNoPagadoNoImpideAnularNiSeMuestraComoConciliado() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        Pago p = pagoConciliado(w, f, "60000", EstadoPago.Pendiente);
        PagoResponseDTO antes = w.pagoService.obtenerPorId(p.getId());
        assertFalse(antes.isConciliado());
        assertNull(antes.getConciliadoEn());
        assertEquals("Anulado", w.pagoService.anular(p.getId(), "Ya no aplica").getEstado());
    }

    @Test
    void confirmarUnPendienteLimpiaUnaMarcaAntiguaPeroReconfirmarConservaLaConciliacion() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        Pago antiguo = pagoConciliado(w, f, "30000", EstadoPago.Vencido);
        assertFalse(w.pagoService.actualizarEstado(antiguo.getId(), "Pagado").isConciliado());
        assertNull(antiguo.getConciliadoEn());
        assertNull(antiguo.getConciliadoPorUsuarioId());

        Pago conciliado = pagoConciliado(w, f, "30000", EstadoPago.Pagado);
        assertTrue(w.pagoService.actualizarEstado(conciliado.getId(), "Pagado").isConciliado()); // doble clic
        assertNotNull(conciliado.getConciliadoEn());
    }

    @Test
    void siLaConfirmacionSeRechazaPorSobrepagoNoSeTocaLaMarca() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        Pago antiguo = pagoConciliado(w, f, "80000", EstadoPago.Pendiente);
        w.pagoDirecto(f, "50000", EstadoPago.Pagado, com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        assertThrows(RuntimeException.class, () -> w.pagoService.actualizarEstado(antiguo.getId(), "Pagado"));
        assertNotNull(antiguo.getConciliadoEn());
    }

    @Test
    void laRespuestaTraeReferenciaYConciliacion() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        Pago p = pagoConciliado(w, f, "60000", EstadoPago.Pagado);
        PagoResponseDTO r = w.pagoService.obtenerPorId(p.getId());
        assertEquals("TRX-1", r.getReferencia());
        assertTrue(r.isConciliado());
        assertEquals(p.getConciliadoEn(), r.getConciliadoEn());
    }

    // ---- F1 1.1 Tesoreria ----

    @Test
    void unPagoPagadoDejaUnMovimientoEnLaCuentaDeSuMetodoYSeAnulaConElPago() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO r = w.pagoService.registrarPago(dto(f.getId(), "40000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertEquals(1, w.tesoreria.movimientos.size());
        var mov = w.tesoreria.movimientoDe("PAGO", r.getId()).orElseThrow();
        assertEquals(w.tesoreria.cuenta("Caja general").getId(), mov.getCuentaId()); // metodo 1 = Efectivo
        assertEquals("INGRESO", mov.getTipo());
        assertTrue(Fakes.igual("40000", mov.getMonto()));
        assertTrue(Fakes.igual("40000", w.tesoreria.servicio.listarCuentas().stream()
                .filter(c -> c.nombre().equals("Caja general")).findFirst().orElseThrow().saldo()));

        w.pagoService.anular(r.getId(), "Error de digitacion");
        assertTrue(mov.getAnulado());
        assertTrue(Fakes.igual("0", w.tesoreria.servicio.listarCuentas().stream()
                .filter(c -> c.nombre().equals("Caja general")).findFirst().orElseThrow().saldo()));
    }

    @Test
    void soloLosPagosPagadosEntranAlLibroYConfirmarUnPendienteLoRegistraUnaVez() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO pendiente = w.pagoService.registrarPago(dto(f.getId(), "30000", "Pendiente", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertTrue(w.tesoreria.movimientos.isEmpty(), "un pago pendiente no es dinero recibido");
        w.pagoService.anular(pendiente.getId(), "Ya no se cobra"); // anular algo sin movimiento no falla
        PagoResponseDTO otro = w.pagoService.registrarPago(dto(f.getId(), "30000", "Pendiente", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        w.pagoService.actualizarEstado(otro.getId(), "Pagado");
        assertEquals(1, w.tesoreria.movimientos.size());
        w.pagoService.actualizarEstado(otro.getId(), "Pagado"); // reconfirmar no duplica
        assertEquals(1, w.tesoreria.movimientos.size());
    }

    @Test
    void unPagoAnteriorAF1QueSeReconfirmaNoEntraAlLibro() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        PagoResponseDTO r = w.pagoService.registrarPago(dto(f.getId(), "30000", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        w.tesoreria.movimientos.clear(); // como si el pago fuera anterior a la version
        w.pagoService.actualizarEstado(r.getId(), "Pagado");
        assertTrue(w.tesoreria.movimientos.isEmpty());
        w.pagoService.anular(r.getId(), "Se anula un pago historico"); // y anularlo tampoco falla
    }

    @Test
    void laFacturaAnuladaNoTieneSaldoPendiente() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        assertTrue(Fakes.igual("100000", w.pagoService.calcularSaldoPendiente(f.getId())));
        w.facturaService.anular(f.getId(), "Cobro duplicado");
        assertTrue(Fakes.igual("0", w.pagoService.calcularSaldoPendiente(f.getId())));
    }

    @Test
    void elMontoSeGuardaConDosDecimalesYSeValidaConEseValor() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100.00", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        w.pagoService.registrarPago(dto(f.getId(), "99.996", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()));
        assertEquals(new BigDecimal("100.00"), w.pagos.get(w.pagos.size() - 1).getMonto());
        assertThrows(RuntimeException.class, () -> w.pagoService.registrarPago(
                dto(f.getId(), "0.004", "Pagado", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())));
    }
}
