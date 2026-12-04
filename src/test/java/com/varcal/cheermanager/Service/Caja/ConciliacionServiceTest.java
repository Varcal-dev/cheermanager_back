package com.varcal.cheermanager.Service.Caja;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Controller.Financiero.PagoController;
import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.Pago;
import com.varcal.cheermanager.Service.Inventario.VentaService;
import com.varcal.cheermanager.Utils.RequiresPermission;
import com.varcal.cheermanager.testsupport.MundoFinanciero;

/** F0-2: conciliacion de pagos y su relacion con la anulacion. Sin base de datos. */
class ConciliacionServiceTest {

    private final MundoFinanciero w = new MundoFinanciero();
    private final ConciliacionService servicio = new ConciliacionService(w.pagoRepository, w.facturaRepository, null, null);

    private Pago transferencia() {
        Factura f = w.factura(1, "100000", com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(5));
        Pago p = w.pagoDirecto(f, "50000", EstadoPago.Pagado,
                com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        p.getMetodoPago().setMetodo("Transferencia bancaria");
        return p;
    }

    @Test
    void conciliarImpideAnularYQuitarLaConciliacionLoPermite() {
        Pago p = transferencia();
        assertEquals(1, servicio.marcar(List.of(p.getId()), true));
        assertThrows(RuntimeException.class, () -> w.pagoService.anular(p.getId(), "Cobro duplicado"));

        assertEquals(1, servicio.marcar(List.of(p.getId()), false));
        assertNull(p.getConciliadoEn());
        assertNull(p.getConciliadoPorUsuarioId());
        assertEquals("Anulado", w.pagoService.anular(p.getId(), "Cobro duplicado").getEstado());
    }

    @Test
    void unPagoAnuladoNoSeConcilia() {
        Pago p = transferencia();
        w.pagoService.anular(p.getId(), "Cobro duplicado");
        assertThrows(RuntimeException.class, () -> servicio.marcar(List.of(p.getId()), true));
        assertNull(p.getConciliadoEn());
    }

    @Test
    void marcarBloqueaTodasLasFacturasEnOrdenAntesDeLeerCualquierPago() {
        Pago a = transferencia();
        Pago b = transferencia();
        w.bitacora.clear();
        servicio.marcar(List.of(b.getId(), a.getId(), b.getId()), true);
        assertEquals(List.of(
                "bloquear factura " + a.getFactura().getId(),
                "bloquear factura " + b.getFactura().getId(),
                "leer pago " + b.getId(),
                "leer pago " + a.getId()), w.bitacora);
    }

    @Test
    void editarLaReferenciaBloqueaLaFacturaAntesDeLeerElPago() {
        Pago p = transferencia();
        w.bitacora.clear();
        assertEquals("ABC", servicio.actualizarReferencia(p.getId(), " ABC ").referencia());
        assertEquals(List.of("bloquear factura " + p.getFactura().getId(), "leer pago " + p.getId()), w.bitacora);
    }

    @Test
    void unPagoQueNoExisteSeRechazaSinBloquearNada() {
        w.bitacora.clear();
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.marcar(List.of(999), true));
        assertTrue(e.getMessage().contains("999"));
        assertTrue(w.bitacora.isEmpty(), w.bitacora.toString());
    }

    @Test
    void laAccionDeQuitarConciliacionExigeElPermisoYLaQuita() throws Exception {
        assertEquals("conciliar_pagos", PagoController.class.getMethod("quitarConciliacion", Integer.class)
                .getAnnotation(RequiresPermission.class).value());
        Pago p = transferencia();
        servicio.marcar(List.of(p.getId()), true);
        new PagoController(w.pagoService, servicio).quitarConciliacion(p.getId());
        assertNull(p.getConciliadoEn());
        assertEquals(EstadoPago.Pagado, p.getEstado());
    }

    // Sin READ_COMMITTED, MySQL mostraria despues del bloqueo la foto anterior (probado en MySqlRealIT).
    @Test
    void lasOperacionesQueBloqueanLaFacturaUsanReadCommitted() throws Exception {
        for (var metodo : List.of(
                ConciliacionService.class.getMethod("marcar", List.class, boolean.class),
                ConciliacionService.class.getMethod("actualizarReferencia", Integer.class, String.class),
                VentaService.class.getMethod("anular", Integer.class, String.class))) {
            assertEquals(Isolation.READ_COMMITTED, metodo.getAnnotation(Transactional.class).isolation(),
                    metodo.getName());
        }
    }
}
