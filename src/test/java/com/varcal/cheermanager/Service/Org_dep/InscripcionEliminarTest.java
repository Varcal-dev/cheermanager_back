package com.varcal.cheermanager.Service.Org_dep;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.Pago;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;

/** A1: al eliminar una inscripcion, una factura con solo pagos ANULADOS se anula; con un pago vivo se conserva. */
class InscripcionEliminarTest {

    private final InscripcionRepository inscripciones = mock(InscripcionRepository.class);
    private final FacturaRepository facturas = mock(FacturaRepository.class);
    private final PagoRepository pagos = mock(PagoRepository.class);
    private final FacturaService facturaService = mock(FacturaService.class);
    private final InscripcionService service = new InscripcionService();
    private Factura factura;

    private static Pago pago(EstadoPago estado) {
        Pago p = new Pago();
        p.setEstado(estado);
        return p;
    }

    @BeforeEach
    void preparar() {
        ReflectionTestUtils.setField(service, "inscripcionRepository", inscripciones);
        ReflectionTestUtils.setField(service, "facturaRepository", facturas);
        ReflectionTestUtils.setField(service, "pagoRepository", pagos);
        ReflectionTestUtils.setField(service, "facturaService", facturaService);
        factura = new Factura();
        factura.setId(5);
        when(inscripciones.existsById(9)).thenReturn(true);
        when(facturas.findByInscripcionId(9)).thenReturn(List.of(factura));
        when(facturas.findByIdForUpdate(5)).thenReturn(Optional.of(factura));
    }

    @Test
    void conSoloPagosAnuladosLaFacturaSeAnula() {
        when(pagos.findByFacturaId(5)).thenReturn(List.of(pago(EstadoPago.Anulado), pago(EstadoPago.Anulado)));
        service.eliminarInscripcion(9);
        verify(facturaService).marcarAnulada(eq(factura), anyString(), any(), any());
        verify(inscripciones).deleteById(9);
    }

    @Test
    void conUnPagoVivoLaFacturaSeConservaDesvinculada() {
        when(pagos.findByFacturaId(5)).thenReturn(List.of(pago(EstadoPago.Anulado), pago(EstadoPago.Pagado)));
        service.eliminarInscripcion(9);
        verify(facturaService, never()).marcarAnulada(any(), anyString(), any(), any());
        verify(facturas).save(factura);
        verify(inscripciones).deleteById(9);
    }

    @Test
    void sinPagosLaFacturaSeAnula() {
        when(pagos.findByFacturaId(5)).thenReturn(List.of());
        service.eliminarInscripcion(9);
        verify(facturaService).marcarAnulada(eq(factura), anyString(), any(), any());
    }
}
