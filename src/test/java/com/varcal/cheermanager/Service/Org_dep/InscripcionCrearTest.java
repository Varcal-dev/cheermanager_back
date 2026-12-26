package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.DTO.Org_dep.InscripcionDto;
import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Models.Org_dep.Temporada;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.repository.Financiero.PlanPagoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;
import com.varcal.cheermanager.repository.Org_dep.TemporadaRepository;

/** 1.6: validaciones al crear una inscripcion (retirado, duplicada, temporada terminada, plan vigente, vencimiento). */
class InscripcionCrearTest {

    private final InscripcionRepository inscripciones = mock(InscripcionRepository.class);
    private final TemporadaRepository temporadas = mock(TemporadaRepository.class);
    private final DeportistaRepository deportistas = mock(DeportistaRepository.class);
    private final PlanPagoRepository planes = mock(PlanPagoRepository.class);
    private final FacturaInscripcionService facturacion = mock(FacturaInscripcionService.class);
    private final InscripcionService service = new InscripcionService();
    private Deportista deportista;
    private PlanPago plan;
    private Temporada temporada;
    private final LocalDate hoy = LocalDate.now();

    @BeforeEach
    void preparar() {
        ReflectionTestUtils.setField(service, "inscripcionRepository", inscripciones);
        ReflectionTestUtils.setField(service, "temporadaRepository", temporadas);
        ReflectionTestUtils.setField(service, "deportistaRepository", deportistas);
        ReflectionTestUtils.setField(service, "planPagoRepository", planes);
        ReflectionTestUtils.setField(service, "facturaInscripcion", facturacion);
        deportista = new Deportista();
        deportista.setId(10);
        plan = new PlanPago();
        plan.setId(1);
        plan.setNombre("Anual");
        temporada = new Temporada();
        temporada.setId(3);
        temporada.setNombre("2027");
        temporada.setFechaInicio(hoy.minusMonths(1));
        temporada.setFechaFin(hoy.plusMonths(8));
        when(deportistas.findById(10)).thenReturn(Optional.of(deportista));
        when(planes.findById(1)).thenReturn(Optional.of(plan));
        when(temporadas.findById(3)).thenReturn(Optional.of(temporada));
        when(inscripciones.findByDeportistaIdAndEstado(10, Inscripcion.EstadoInscripcion.Activa)).thenReturn(List.of());
        when(inscripciones.save(any(Inscripcion.class))).thenAnswer(i -> i.getArgument(0));
    }

    private InscripcionDto dto() {
        InscripcionDto d = new InscripcionDto();
        d.setDeportistaId(10);
        d.setPlanPagoId(1);
        d.setFechaInscripcion(hoy);
        d.setEstado("Activa");
        d.setTemporadaId(3);
        return d;
    }

    private String rechazo(InscripcionDto d) {
        RuntimeException e = assertThrows(RuntimeException.class, () -> service.crearInscripcion(d));
        verify(inscripciones, never()).save(any());
        return e.getMessage();
    }

    @Test
    void sinVencimientoVenceAlCerrarLaTemporada() {
        Inscripcion i = service.crearInscripcion(dto());
        assertEquals(temporada.getFechaFin(), i.getFechaVencimiento());
    }

    @Test
    void conVencimientoExplicitoSeRespeta() {
        InscripcionDto d = dto();
        d.setFechaVencimiento(hoy.plusMonths(2));
        assertEquals(hoy.plusMonths(2), service.crearInscripcion(d).getFechaVencimiento());
    }

    @Test
    void unDeportistaRetiradoNoSeInscribe() {
        EstadoPersona retirado = new EstadoPersona();
        retirado.setEstado("Retirado");
        deportista.setEstado(retirado);
        assertTrue(rechazo(dto()).contains("retirado"));
    }

    @Test
    void noSeDuplicaLaInscripcionActivaDeLaMismaTemporada() {
        Inscripcion existente = new Inscripcion();
        existente.setTemporada(temporada);
        existente.setEstado(Inscripcion.EstadoInscripcion.Activa);
        when(inscripciones.findByDeportistaIdAndEstado(10, Inscripcion.EstadoInscripcion.Activa))
                .thenReturn(List.of(existente));
        assertTrue(rechazo(dto()).contains("ya tiene una inscripcion activa"));
    }

    @Test
    void sePuedeInscribirEnLaTemporadaSiguienteAunqueLaActualSigaActiva() {
        Temporada actual = new Temporada();
        actual.setId(2);
        Inscripcion existente = new Inscripcion();
        existente.setTemporada(actual);
        when(inscripciones.findByDeportistaIdAndEstado(10, Inscripcion.EstadoInscripcion.Activa))
                .thenReturn(List.of(existente));
        service.crearInscripcion(dto());
        verify(inscripciones).save(any(Inscripcion.class));
    }

    @Test
    void unaTemporadaTerminadaSeRechaza() {
        temporada.setFechaFin(hoy.minusDays(1));
        assertTrue(rechazo(dto()).contains("ya termino"));
    }

    @Test
    void elVencimientoNoPuedeSerAnteriorALaInscripcion() {
        InscripcionDto d = dto();
        d.setFechaVencimiento(hoy.minusDays(1));
        assertTrue(rechazo(d).contains("vencimiento"));
    }

    @Test
    void unPlanDesactivadoOFueraDeVigenciaSeRechaza() {
        plan.setActivo(false);
        assertTrue(rechazo(dto()).contains("desactivado"));
        plan.setActivo(true);
        plan.setFechaVigenciaFin(hoy.minusDays(1));
        assertTrue(rechazo(dto()).contains("fuera de su vigencia"));
    }

    @Test
    void unEstadoInvalidoSeRechazaConMensajeClaro() {
        InscripcionDto d = dto();
        d.setEstado("Otra");
        assertTrue(rechazo(d).contains("Estado de inscripcion invalido"));
    }
}
