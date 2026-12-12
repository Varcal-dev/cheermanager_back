package com.varcal.cheermanager.Service.Financiero;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Financiero.PlanPagoDTO;
import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Financiero.TipoPlanPago;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.repository.Financiero.PlanPagoRepository;
import com.varcal.cheermanager.repository.Historiales.HistorialPlanesDeportistaRepository;
import com.varcal.cheermanager.repository.Financiero.TipoPlanPagoRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;

import jakarta.persistence.EntityNotFoundException;

/** Catalogo de planes: el conteo de inscritos usa la columna que corresponde a cada categoria. */
class PlanPagoServiceTest {

    PlanPagoRepository planes = mock(PlanPagoRepository.class);
    TipoPlanPagoRepository tipos = mock(TipoPlanPagoRepository.class);
    InscripcionRepository inscripciones = mock(InscripcionRepository.class);
    HistorialPlanesDeportistaRepository historial = mock(HistorialPlanesDeportistaRepository.class);
    PlanPagoService servicio;

    @BeforeEach
    void preparar() {
        servicio = new PlanPagoService(planes, tipos, inscripciones, historial);
        when(planes.save(any(PlanPago.class))).thenAnswer(a -> {
            PlanPago p = a.getArgument(0);
            if (p.getId() == null) p.setId(100);
            return p;
        });
    }

    private static TipoPlanPago tipo(int id, TipoPlanPago.Categoria categoria) {
        TipoPlanPago t = new TipoPlanPago();
        t.setId(id);
        t.setNombre("Tipo " + id);
        t.setCategoria(categoria);
        return t;
    }

    private static PlanPagoDTO dto(int tipoId) {
        PlanPagoDTO d = new PlanPagoDTO();
        d.setNombre("Plan basico");
        d.setTipoPlanId(tipoId);
        d.setValorMensual(new BigDecimal("80000"));
        d.setFechaVigenciaInicio(LocalDate.of(2026, 1, 1));
        return d;
    }

    @Test
    void crearConUnTipoInexistenteFalla() {
        when(tipos.findById(9)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> servicio.crearPlan(dto(9)));
        verify(planes, never()).save(any(PlanPago.class));
    }

    @Test
    void unPlanNuevoNaceActivoSiNoSeIndica() {
        when(tipos.findById(1)).thenReturn(Optional.of(tipo(1, TipoPlanPago.Categoria.mensualidad)));
        PlanPagoDTO creado = servicio.crearPlan(dto(1));
        assertTrue(creado.getActivo());
        assertEquals(new BigDecimal("80000"), creado.getValorMensual());
        assertEquals("mensualidad", creado.getCategoria());
    }

    @Test
    void sePuedeCrearUnPlanInactivoExplicitamente() {
        when(tipos.findById(1)).thenReturn(Optional.of(tipo(1, TipoPlanPago.Categoria.mensualidad)));
        PlanPagoDTO d = dto(1);
        d.setActivo(false);
        assertFalse(servicio.crearPlan(d).getActivo());
    }

    @Test
    void losInscritosDeUnPlanDeMensualidadSeCuentanPorSuColumna() {
        PlanPago plan = new PlanPago();
        plan.setId(7);
        plan.setTipoPlan(tipo(1, TipoPlanPago.Categoria.mensualidad));
        when(planes.findById(7)).thenReturn(Optional.of(plan));
        when(inscripciones.countByPlanMensualidadIdAndEstado(7, Inscripcion.EstadoInscripcion.Activa)).thenReturn(12L);
        when(inscripciones.countByPlanPagoIdAndEstado(7, Inscripcion.EstadoInscripcion.Activa)).thenReturn(99L);
        assertEquals(12L, servicio.obtenerPorId(7).getDeportistasInscritos());
    }

    @Test
    void losInscritosDeUnPlanDeInscripcionSeCuentanPorSuColumna() {
        PlanPago plan = new PlanPago();
        plan.setId(8);
        plan.setTipoPlan(tipo(2, TipoPlanPago.Categoria.inscripcion));
        when(planes.findById(8)).thenReturn(Optional.of(plan));
        when(inscripciones.countByPlanPagoIdAndEstado(8, Inscripcion.EstadoInscripcion.Activa)).thenReturn(4L);
        when(inscripciones.countByPlanMensualidadIdAndEstado(8, Inscripcion.EstadoInscripcion.Activa)).thenReturn(99L);
        assertEquals(4L, servicio.obtenerPorId(8).getDeportistasInscritos());
    }

    @Test
    void listarPorCategoriaFiltraYDescartaPlanesSinTipo() {
        PlanPago mensual = new PlanPago();
        mensual.setId(1);
        mensual.setTipoPlan(tipo(1, TipoPlanPago.Categoria.mensualidad));
        PlanPago insc = new PlanPago();
        insc.setId(2);
        insc.setTipoPlan(tipo(2, TipoPlanPago.Categoria.inscripcion));
        PlanPago sinTipo = new PlanPago();
        sinTipo.setId(3);
        when(planes.findAll()).thenReturn(List.of(mensual, insc, sinTipo));
        List<PlanPagoDTO> r = servicio.listarPlanesPorCategoria(TipoPlanPago.Categoria.mensualidad);
        assertEquals(1, r.size());
        assertEquals(1, r.get(0).getId());
    }

    @Test
    void actualizarUnPlanInexistenteFalla() {
        when(planes.findById(404)).thenReturn(Optional.empty());
        assertThrows(EntityNotFoundException.class, () -> servicio.actualizarPlan(404, dto(1)));
    }

    @Test
    void eliminarUnPlanInexistenteFallaYUnoExistenteSeBorra() {
        when(planes.existsById(404)).thenReturn(false);
        assertThrows(EntityNotFoundException.class, () -> servicio.eliminarPlan(404));
        verify(planes, never()).deleteById(any());

        when(planes.existsById(7)).thenReturn(true);
        servicio.eliminarPlan(7);
        verify(planes).deleteById(7);
    }

    @Test
    void unPlanEnUsoComoInscripcionOMensualidadOEnElHistorialNoSeElimina() {
        when(planes.existsById(7)).thenReturn(true);

        when(inscripciones.existsByPlanPagoId(7)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> servicio.eliminarPlan(7));

        when(inscripciones.existsByPlanPagoId(7)).thenReturn(false);
        when(inscripciones.existsByPlanMensualidadId(7)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> servicio.eliminarPlan(7));

        when(inscripciones.existsByPlanMensualidadId(7)).thenReturn(false);
        when(historial.existsByPlanPagoId(7)).thenReturn(true);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> servicio.eliminarPlan(7));
        assertTrue(e.getMessage().contains("Desactívalo"));

        verify(planes, never()).deleteById(any());
    }
}
