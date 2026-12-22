package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import com.varcal.cheermanager.DTO.Financiero.ResumenGeneracionCobrosDTO;
import com.varcal.cheermanager.Models.Financiero.Convenio;
import com.varcal.cheermanager.Models.Financiero.Descuento;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Models.Org_dep.Temporada;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Utils.CalendarioHabil;
import com.varcal.cheermanager.repository.Financiero.ConvenioRepository;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/**
 * Cobro mensual (CobroMensualService.generarCobrosMensualidad): que inscripciones se cobran, una sola mensualidad por
 * periodo aunque dos procesos corran a la vez, un fallo no detiene el lote y como se combinan los descuentos.
 * Fija el comportamiento ANTES de separar el cobro mensual en su propio servicio.
 */
class InscripcionCobroMensualTest {

    static final String PERIODO = "2026-08";

    InscripcionRepository inscripciones;
    FacturaRepository facturas;
    ConvenioRepository convenios;
    CobroMensualService servicio;

    @BeforeEach
    void setUp() {
        inscripciones = mock(InscripcionRepository.class);
        facturas = mock(FacturaRepository.class);
        convenios = mock(ConvenioRepository.class);
        FacturaInscripcionService facturacion = new FacturaInscripcionService();
        Fakes.inyectar(facturacion, "facturaRepository", facturas);
        Fakes.inyectar(facturacion, "convenioRepository", convenios);
        servicio = new CobroMensualService();
        Fakes.inyectar(servicio, "inscripcionRepository", inscripciones);
        Fakes.inyectar(servicio, "facturaRepository", facturas);
        Fakes.inyectar(servicio, "txManager", mock(PlatformTransactionManager.class));
        Fakes.inyectar(servicio, "facturaInscripcion", facturacion);
        when(facturas.save(any(Factura.class))).thenAnswer(i -> i.getArgument(0));
        when(facturas.findByInscripcionIdAndPeriodo(anyInt(), anyString())).thenReturn(Optional.empty());
    }

    // ---------- fixtures ----------

    private static PlanPago plan(String valor, String descuentoPct) {
        PlanPago p = new PlanPago();
        p.setId(1);
        p.setNombre("Mensual");
        p.setValorMensual(new BigDecimal(valor));
        p.setDescuentoPorcentaje(descuentoPct == null ? null : new BigDecimal(descuentoPct));
        return p;
    }

    private Inscripcion inscripcion(int id, PlanPago plan) {
        Deportista d = new Deportista();
        d.setId(id * 10);
        d.setPersona(new Persona());
        Inscripcion i = new Inscripcion();
        i.setId(id);
        i.setDeportista(d);
        i.setPlanMensualidad(plan);
        i.setFechaInscripcion(LocalDate.of(2026, 1, 15));
        i.setEstado(Inscripcion.EstadoInscripcion.Activa);
        when(inscripciones.findById(id)).thenReturn(Optional.of(i));
        return i;
    }

    private void activas(Inscripcion... lista) {
        when(inscripciones.findByEstadoAndPlanMensualidadIsNotNull(Inscripcion.EstadoInscripcion.Activa))
                .thenReturn(List.of(lista));
    }

    private Factura unicaFacturaGuardada() {
        ArgumentCaptor<Factura> c = ArgumentCaptor.forClass(Factura.class);
        verify(facturas).save(c.capture());
        return c.getValue();
    }

    private static Descuento descuento(String pct, boolean activo, LocalDate ini, LocalDate fin) {
        Descuento d = new Descuento();
        d.setPorcentaje(new BigDecimal(pct));
        d.setActivo(activo);
        d.setFechaInicio(ini);
        d.setFechaFin(fin);
        return d;
    }

    private void convenio(Inscripcion i, Descuento d, LocalDate ini, LocalDate fin) {
        Convenio c = new Convenio();
        c.setId(5);
        c.setNombreEmpresa("Acme");
        c.setDescuento(d);
        c.setFechaInicio(ini);
        c.setFechaFin(fin);
        i.getDeportista().setConvenioId(5);
        when(convenios.findById(5)).thenReturn(Optional.of(c));
    }

    // ---------- que se cobra ----------

    @Test
    void unPeriodoConFormatoInvalidoSeRechazaConUnMensajeClaro() {
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.generarCobrosMensualidad("08-2026"));
        assertTrue(e.getMessage().contains("yyyy-MM"), e.getMessage());
        verifyNoInteractions(inscripciones);
    }

    @Test
    void unPlanDesactivadoOFueraDeVigenciaDejaDeFacturar() {
        PlanPago inactivo = plan("100000", null);
        inactivo.setActivo(false);
        PlanPago vencido = plan("100000", null);
        vencido.setFechaVigenciaFin(LocalDate.of(2026, 7, 31));
        PlanPago vigente = plan("100000", null);
        vigente.setFechaVigenciaFin(LocalDate.of(2026, 12, 31));
        activas(inscripcion(1, inactivo), inscripcion(2, vencido), inscripcion(3, vigente));

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(1, r.getFacturasGeneradas());
        assertEquals(2, r.getOmitidasPorPlan());
    }

    @Test
    void laMensualidadSeEmiteElPrimerDiaHabilYVenceAlosDiezDias() {
        activas(inscripcion(1, plan("100000", null)));

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(1, r.getFacturasGeneradas());
        Factura f = unicaFacturaGuardada();
        LocalDate primerHabil = CalendarioHabil.primerDiaHabil(YearMonth.parse(PERIODO));
        assertEquals(primerHabil, f.getFechaEmision());
        assertNotEquals(DayOfWeek.SATURDAY, primerHabil.getDayOfWeek());
        assertNotEquals(DayOfWeek.SUNDAY, primerHabil.getDayOfWeek());
        assertEquals(primerHabil.plusDays(10), f.getFechaVencimiento());
        assertEquals(PERIODO, f.getPeriodo());
        assertEquals("MENSUALIDAD", f.getConcepto());
        assertEquals(new BigDecimal("100000.00"), f.getTotal());
        assertTrue(f.getNumeroFactura().startsWith("FAC-"), f.getNumeroFactura());
    }

    @Test
    void noSeCobraHaciaAtrasLaInscripcionDeUnMesPosterior() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        i.setFechaInscripcion(LocalDate.of(2026, 9, 1));
        activas(i);

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(0, r.getFacturasGeneradas());
        verify(facturas, never()).save(any());
    }

    @Test
    void noSeCobraSiLaTemporadaTodaviaNoEmpezo() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        Temporada t = new Temporada();
        t.setFechaInicio(LocalDate.of(2026, 9, 1));
        i.setTemporada(t);
        activas(i);

        assertEquals(0, servicio.generarCobrosMensualidad(PERIODO).getFacturasGeneradas());
        verify(facturas, never()).save(any());
    }

    @Test
    void noSeCobranMesesPosterioresAlVencimientoDeLaMembresia() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        i.setFechaVencimiento(LocalDate.of(2026, 7, 31));
        activas(i);

        assertEquals(0, servicio.generarCobrosMensualidad(PERIODO).getFacturasGeneradas());
        verify(facturas, never()).save(any());
    }

    @Test
    void laMembresiaQueVenceDentroDelMesSiSeCobraEseMes() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        i.setFechaVencimiento(LocalDate.of(2026, 8, 1));
        activas(i);

        assertEquals(1, servicio.generarCobrosMensualidad(PERIODO).getFacturasGeneradas());
    }

    @Test
    void unPeriodoYaFacturadoNoSeDuplicaAunqueLaFacturaEsteAnulada() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        Factura anulada = new Factura();
        anulada.setAnulada(true);
        when(facturas.findByInscripcionIdAndPeriodo(1, PERIODO)).thenReturn(Optional.of(anulada));
        activas(i);

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(0, r.getFacturasGeneradas());
        assertEquals(1, r.getYaFacturadas());
        verify(facturas, never()).save(any());
    }

    // ---------- concurrencia y errores ----------

    @Test
    void siOtroProcesoGanaLaCarreraElChoqueDelUniqueCuentaComoYaFacturadaYNoComoError() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        activas(i);
        // 1.a consulta (lote) y 2.a (dentro de la transaccion nueva): vacias. 3.a (tras el choque): ya existe.
        when(facturas.findByInscripcionIdAndPeriodo(1, PERIODO))
                .thenReturn(Optional.empty(), Optional.empty(), Optional.of(new Factura()));
        when(facturas.save(any(Factura.class))).thenThrow(new DataIntegrityViolationException("uk_factura_mensualidad"));

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(0, r.getFacturasGeneradas());
        assertEquals(1, r.getYaFacturadas());
        assertTrue(r.getErrores().isEmpty(), "una colision no debe reportarse como error: " + r.getErrores());
    }

    @Test
    void unChoqueQueNoEsDeLaMensualidadSeReintentaUnaVezYLuegoSeReportaComoError() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        activas(i);
        when(facturas.save(any(Factura.class))).thenThrow(new DataIntegrityViolationException("numero_factura repetido"));

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(0, r.getFacturasGeneradas());
        assertEquals(1, r.getErrores().size());
        assertTrue(r.getErrores().get(0).startsWith("Inscripción #1"), r.getErrores().get(0));
        verify(facturas, times(2)).save(any(Factura.class)); // 2 intentos exactos
    }

    @Test
    void unaInscripcionQueFallaNoImpideFacturarLasDemas() {
        Inscripcion mala = inscripcion(1, plan("100000", null));
        Inscripcion buena = inscripcion(2, plan("50000", null));
        when(inscripciones.findById(1)).thenReturn(Optional.empty()); // desaparece entre la lista y la factura
        activas(mala, buena);

        ResumenGeneracionCobrosDTO r = servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(1, r.getFacturasGeneradas());
        assertEquals(1, r.getErrores().size());
        assertTrue(r.getErrores().get(0).startsWith("Inscripción #1"), r.getErrores().get(0));
        assertEquals(new BigDecimal("50000.00"), unicaFacturaGuardada().getTotal());
    }

    // ---------- descuentos ----------

    @Test
    void elDescuentoPropioDelPlanSeAplicaYQuedaEnLaDescripcion() {
        activas(inscripcion(1, plan("100000", "10")));

        servicio.generarCobrosMensualidad(PERIODO);

        Factura f = unicaFacturaGuardada();
        assertEquals(new BigDecimal("90000.00"), f.getTotal());
        assertTrue(f.getDescripcion().contains("descuento de plan 10"), f.getDescripcion());
        assertNull(f.getDescuento());
    }

    @Test
    void elDescuentoDelPlanYElDelConvenioSeCombinanMultiplicativamenteNoSeSuman() {
        Inscripcion i = inscripcion(1, plan("100000", "10"));
        Descuento d = descuento("20", true, null, null);
        convenio(i, d, null, null);
        activas(i);

        servicio.generarCobrosMensualidad(PERIODO);

        Factura f = unicaFacturaGuardada();
        // 100000 * 0.90 * 0.80 = 72000 (sumarlos daria 70000)
        assertEquals(new BigDecimal("72000.00"), f.getTotal());
        assertSame(d, f.getDescuento());
        assertTrue(f.getDescripcion().contains("convenio 'Acme'"), f.getDescripcion());
    }

    @Test
    void unConvenioVencidoONoVigenteEnLaFechaDeEmisionNoDescuenta() {
        Inscripcion i = inscripcion(1, plan("100000", null));
        convenio(i, descuento("20", true, null, null), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 7, 31));
        activas(i);

        servicio.generarCobrosMensualidad(PERIODO);

        assertEquals(new BigDecimal("100000.00"), unicaFacturaGuardada().getTotal());
    }

    @Test
    void unDescuentoDeConvenioInactivoOFueraDeSuVigenciaNoSeAplica() {
        Inscripcion inactivo = inscripcion(1, plan("100000", null));
        convenio(inactivo, descuento("20", false, null, null), null, null);
        activas(inactivo);
        servicio.generarCobrosMensualidad(PERIODO);
        assertEquals(new BigDecimal("100000.00"), unicaFacturaGuardada().getTotal());

        reset(facturas);
        when(facturas.save(any(Factura.class))).thenAnswer(x -> x.getArgument(0));
        when(facturas.findByInscripcionIdAndPeriodo(anyInt(), anyString())).thenReturn(Optional.empty());
        Inscripcion vencido = inscripcion(2, plan("100000", null));
        convenio(vencido, descuento("20", true, null, LocalDate.of(2026, 6, 30)), null, null);
        activas(vencido);
        servicio.generarCobrosMensualidad(PERIODO);
        assertEquals(new BigDecimal("100000.00"), unicaFacturaGuardada().getTotal());
    }

    @Test
    void elTotalSeRedondeaADosDecimalesHaciaArribaEnLaMitad() {
        activas(inscripcion(1, plan("33333.33", "7.5")));

        servicio.generarCobrosMensualidad(PERIODO);

        // 33333.33 * 0.9250 = 30833.33025 -> 30833.33
        assertEquals(new BigDecimal("30833.33"), unicaFacturaGuardada().getTotal());
    }

    @Test
    void elNumeroDeFacturaSaltaLosYaOcupados() {
        activas(inscripcion(1, plan("100000", null)));
        when(facturas.countByNumeroFacturaStartingWith(anyString())).thenReturn(4L);
        // el 0005 ya existe (p. ej. creado por otro proceso): se toma el 0006
        when(facturas.findByNumeroFactura(argThat((String n) -> n != null && n.endsWith("-0005"))))
                .thenReturn(Optional.of(new Factura()));

        servicio.generarCobrosMensualidad(PERIODO);

        assertTrue(unicaFacturaGuardada().getNumeroFactura().endsWith("-0006"));
    }
}
