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

    // ------------------------------------------------------------------ F-1: idempotencia

    static PagoDTO conClave(PagoDTO d, String clave) {
        d.setClaveIdempotencia(clave);
        return d;
    }

    static LocalDate hoy() {
        return com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
    }

    @Test
    void laMismaSolicitudDosVecesRegistraUnSoloPagoYDevuelveElMismo() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", hoy().plusDays(5));
        PagoResponseDTO r1 = w.pagoService.registrarPago(conClave(dto(f.getId(), "40000", "Pagado", hoy()), "clave-abc-12345"));
        PagoResponseDTO r2 = w.pagoService.registrarPago(conClave(dto(f.getId(), "40000", "Pagado", hoy()), "clave-abc-12345"));

        assertEquals(1, w.pagos.size(), "el reintento no debe crear otro pago");
        assertEquals(r1.getId(), r2.getId());
        assertTrue(Fakes.igual("60000", w.pagoService.calcularSaldoPendiente(f.getId())), "el saldo se descuenta una sola vez");
    }

    @Test
    void clavesDistintasConLosMismosDatosSiCreanDosPagos() {
        // Dos abonos iguales a proposito (el usuario abre el formulario dos veces) siguen siendo posibles.
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", hoy().plusDays(5));
        w.pagoService.registrarPago(conClave(dto(f.getId(), "30000", "Pagado", hoy()), "clave-uno-11111"));
        w.pagoService.registrarPago(conClave(dto(f.getId(), "30000", "Pagado", hoy()), "clave-dos-22222"));
        assertEquals(2, w.pagos.size());
        assertTrue(Fakes.igual("40000", w.pagoService.calcularSaldoPendiente(f.getId())));
    }

    @Test
    void sinClaveElComportamientoEsElDeSiempre() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", hoy().plusDays(5));
        w.pagoService.registrarPago(dto(f.getId(), "30000", "Pagado", hoy()));
        w.pagoService.registrarPago(dto(f.getId(), "30000", "Pagado", hoy()));
        assertEquals(2, w.pagos.size());
        assertNull(w.pagos.get(0).getClaveIdempotencia());
    }

    @Test
    void laMismaClaveConOtroMontoOOtraFacturaSeRechazaYNoRegistraNada() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f1 = w.factura(1, "100000", hoy().plusDays(5));
        Factura f2 = w.factura(2, "100000", hoy().plusDays(5));
        w.pagoService.registrarPago(conClave(dto(f1.getId(), "40000", "Pagado", hoy()), "clave-abc-12345"));

        RuntimeException otroMonto = assertThrows(RuntimeException.class, () -> w.pagoService
                .registrarPago(conClave(dto(f1.getId(), "50000", "Pagado", hoy()), "clave-abc-12345")));
        assertTrue(otroMonto.getMessage().contains("otros datos"));
        assertThrows(RuntimeException.class, () -> w.pagoService
                .registrarPago(conClave(dto(f2.getId(), "40000", "Pagado", hoy()), "clave-abc-12345")));
        assertEquals(1, w.pagos.size());
    }

    @Test
    void elReintentoDevuelveElPagoOriginalAunqueYaNoQuepaPorSaldo() {
        // Pago completo registrado; el reintento (misma clave) NO debe fallar con "excede el saldo": ya esta registrado.
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", hoy().plusDays(5));
        PagoResponseDTO r1 = w.pagoService.registrarPago(conClave(dto(f.getId(), "100000", "Pagado", hoy()), "clave-abc-12345"));
        PagoResponseDTO r2 = w.pagoService.registrarPago(conClave(dto(f.getId(), "100000", "Pagado", hoy()), "clave-abc-12345"));
        assertEquals(r1.getId(), r2.getId());
        assertEquals(1, w.pagos.size());
    }

    @Test
    void siElPagoOriginalFueAnuladoElReintentoNoLoDaPorBueno() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", hoy().plusDays(5));
        w.pagoService.registrarPago(conClave(dto(f.getId(), "40000", "Pagado", hoy()), "clave-abc-12345"));
        w.pagos.get(0).setEstado(EstadoPago.Anulado);
        RuntimeException e = assertThrows(RuntimeException.class, () -> w.pagoService
                .registrarPago(conClave(dto(f.getId(), "40000", "Pagado", hoy()), "clave-abc-12345")));
        assertTrue(e.getMessage().contains("anulado"));
        assertEquals(1, w.pagos.size());
    }

    @Test
    void conClaveNuevaSiguenAplicandoLasReglasDeSobrepago() {
        MundoFinanciero w = new MundoFinanciero();
        Factura f = w.factura(1, "100000", hoy().plusDays(5));
        w.pagoService.registrarPago(conClave(dto(f.getId(), "70000", "Pagado", hoy()), "clave-uno-11111"));
        RuntimeException e = assertThrows(RuntimeException.class, () -> w.pagoService
                .registrarPago(conClave(dto(f.getId(), "40000", "Pagado", hoy()), "clave-dos-22222")));
        assertTrue(e.getMessage().contains("excede"));
        assertEquals(1, w.pagos.size());
    }

    @Test
    void laClaveDelClienteSeValidaEnElDto() {
        var validador = jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator();
        assertTrue(validador.validateProperty(conClave(new PagoDTO(), "3f2b8c1e-9d4a-4f6b-8a7c-1e2d3c4b5a69"), "claveIdempotencia").isEmpty());
        assertTrue(validador.validateProperty(new PagoDTO(), "claveIdempotencia").isEmpty(), "es opcional");
        assertFalse(validador.validateProperty(conClave(new PagoDTO(), "corta"), "claveIdempotencia").isEmpty());
        assertFalse(validador.validateProperty(conClave(new PagoDTO(), "con espacios y ' comilla 123"), "claveIdempotencia").isEmpty());
        assertFalse(validador.validateProperty(conClave(new PagoDTO(), "x".repeat(65)), "claveIdempotencia").isEmpty());
    }
}
