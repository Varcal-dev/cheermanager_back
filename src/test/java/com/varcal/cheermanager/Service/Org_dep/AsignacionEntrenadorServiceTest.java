package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorResponseDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorUpdateDTO;
import com.varcal.cheermanager.DTO.Persona.HorarioEntrenadorResponseDTO;
import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Horario_Asistencia.Horario;
import com.varcal.cheermanager.Models.Horario_Asistencia.HorarioEntrenamiento;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Models.Org_dep.DiaSemana;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenador;
import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.repository.Horario_Asistencia.HorarioEntrenamientoRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenadorRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Asignaciones entrenador-grupo: duplicados, fechas, cierre sin borrar el historial, edicion y panel de horarios. */
class AsignacionEntrenadorServiceTest {

    GrupoEntrenamientoRepository grupos = mock(GrupoEntrenamientoRepository.class);
    GrupoEntrenadorRepository asignaciones = mock(GrupoEntrenadorRepository.class);
    HorarioEntrenamientoRepository horarios = mock(HorarioEntrenamientoRepository.class);
    EntrenadorRepository entrenadores = mock(EntrenadorRepository.class);
    AsignacionEntrenadorService servicio;

    GrupoEntrenamiento grupoA = grupo(1, "Peewee");

    @BeforeEach
    void preparar() {
        servicio = new AsignacionEntrenadorService();
        Fakes.inyectar(servicio, "grupoEntrenamientoRepository", grupos);
        Fakes.inyectar(servicio, "grupoEntrenadorRepository", asignaciones);
        Fakes.inyectar(servicio, "horarioEntrenamientoRepository", horarios);
        Fakes.inyectar(servicio, "entrenadorRepository", entrenadores);
        when(grupos.findById(1)).thenReturn(Optional.of(grupoA));
    }

    private static GrupoEntrenamiento grupo(int id, String nombre) {
        GrupoEntrenamiento g = new GrupoEntrenamiento();
        g.setId(id);
        g.setNombre(nombre);
        return g;
    }

    @Test
    void noSeAsignaDosVecesElMismoEntrenadorAlMismoGrupo() {
        AsignacionEntrenadorDTO dto = new AsignacionEntrenadorDTO();
        dto.setEntrenadorId(5);
        dto.setGrupoId(1);
        dto.setFechaInicio("2026-12-01");
        when(asignaciones.existsByEntrenadorIdAndGrupoIdAndFechaFinIsNull(5, 1)).thenReturn(true);
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.asignarEntrenadorAGrupo(dto));
        assertTrue(e.getMessage().contains("ya está asignado"), e.getMessage());
        verify(asignaciones, never()).save(any(GrupoEntrenador.class));
    }

    @Test
    void asignarEntrenadorSinFechaFinDejaLaAsignacionActiva() {
        AsignacionEntrenadorDTO dto = new AsignacionEntrenadorDTO();
        dto.setEntrenadorId(5);
        dto.setGrupoId(1);
        dto.setFechaInicio("2026-12-01");
        dto.setFechaFin("");
        dto.setRol("Principal");
        when(entrenadores.findById(5)).thenReturn(Optional.of(new Entrenador()));

        servicio.asignarEntrenadorAGrupo(dto);

        ArgumentCaptor<GrupoEntrenador> c = ArgumentCaptor.forClass(GrupoEntrenador.class);
        verify(asignaciones).save(c.capture());
        assertEquals(LocalDate.of(2026, 12, 1), c.getValue().getFechaInicio());
        assertNull(c.getValue().getFechaFin());
        assertEquals("Principal", c.getValue().getRol());
    }

    @Test
    void finalizarUnaAsignacionLaCierraConHoyYUnaYaCerradaFalla() {
        GrupoEntrenador abierta = new GrupoEntrenador();
        when(asignaciones.findById(1)).thenReturn(Optional.of(abierta));
        servicio.finalizarAsignacionEntrenador(1);
        assertEquals(SuscripcionService.hoy(), abierta.getFechaFin());

        GrupoEntrenador cerrada = new GrupoEntrenador();
        cerrada.setFechaFin(LocalDate.of(2026, 6, 1));
        when(asignaciones.findById(2)).thenReturn(Optional.of(cerrada));
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.finalizarAsignacionEntrenador(2));
        assertTrue(e.getMessage().contains("ya estaba finalizada"), e.getMessage());
        verify(asignaciones, never()).save(eq(cerrada));
    }

    @Test
    void actualizarCambiaElRolYNoReabreUnaAsignacionCerrada() {
        GrupoEntrenador a = new GrupoEntrenador();
        a.setGrupo(grupoA);
        a.setRol("Auxiliar");
        a.setFechaFin(LocalDate.of(2026, 6, 1));
        when(asignaciones.findById(3)).thenReturn(Optional.of(a));
        when(asignaciones.save(a)).thenReturn(a);
        AsignacionEntrenadorUpdateDTO dto = new AsignacionEntrenadorUpdateDTO();
        dto.setRol("Principal");
        dto.setFechaFin("  ");

        AsignacionEntrenadorResponseDTO r = servicio.actualizarAsignacionEntrenador(3, dto);

        assertEquals("Principal", r.getRol());
        assertEquals(LocalDate.of(2026, 6, 1), r.getFechaFin());
    }

    @Test
    void actualizarRechazaUnaFechaFinAnteriorAlInicio() {
        GrupoEntrenador a = new GrupoEntrenador();
        a.setGrupo(grupoA);
        a.setFechaInicio(LocalDate.of(2026, 6, 1));
        when(asignaciones.findById(4)).thenReturn(Optional.of(a));
        AsignacionEntrenadorUpdateDTO dto = new AsignacionEntrenadorUpdateDTO();
        dto.setFechaFin("2026-05-01");
        assertThrows(RuntimeException.class, () -> servicio.actualizarAsignacionEntrenador(4, dto));
    }

    @Test
    void noSeAsignaAUnEntrenadorRetiradoNiConFinAnteriorAlInicio() {
        AsignacionEntrenadorDTO dto = new AsignacionEntrenadorDTO();
        dto.setEntrenadorId(5);
        dto.setGrupoId(1);
        dto.setFechaInicio("2026-12-01");
        Entrenador retirado = new Entrenador();
        com.varcal.cheermanager.Models.Personas.EstadoPersona ep = new com.varcal.cheermanager.Models.Personas.EstadoPersona();
        ep.setEstado("Retirado");
        retirado.setEstado(ep);
        when(entrenadores.findById(5)).thenReturn(Optional.of(retirado));
        assertThrows(RuntimeException.class, () -> servicio.asignarEntrenadorAGrupo(dto));

        when(entrenadores.findById(5)).thenReturn(Optional.of(new Entrenador()));
        dto.setFechaFin("2026-11-01");
        assertThrows(RuntimeException.class, () -> servicio.asignarEntrenadorAGrupo(dto));
        verify(asignaciones, never()).save(any(GrupoEntrenador.class));
    }

    @Test
    void actualizarUnaAsignacionInexistenteFalla() {
        when(asignaciones.findById(99)).thenReturn(Optional.empty());
        assertThrows(RuntimeException.class,
                () -> servicio.actualizarAsignacionEntrenador(99, new AsignacionEntrenadorUpdateDTO()));
    }

    @Test
    void elPanelDeHorariosSoloIncluyeAsignacionesActivasYUnaFilaPorBloque() {
        GrupoEntrenador activa = new GrupoEntrenador();
        activa.setId(7);
        activa.setGrupo(grupoA);
        activa.setRol("Principal");
        GrupoEntrenador cerrada = new GrupoEntrenador();
        cerrada.setId(8);
        cerrada.setGrupo(grupo(2, "Junior"));
        cerrada.setFechaFin(LocalDate.of(2026, 1, 1));
        when(asignaciones.findByEntrenadorIdOrderByFechaInicioDesc(5)).thenReturn(List.of(activa, cerrada));
        when(horarios.findByGrupoEntrenamientoId(1)).thenReturn(List.of(
                bloque(grupoA, 1, "Lunes", 17, 19), bloque(grupoA, 3, "Miercoles", 17, 19)));

        List<HorarioEntrenadorResponseDTO> r = servicio.listarHorarioPorEntrenador(5);

        assertEquals(2, r.size());
        assertTrue(r.stream().allMatch(h -> h.getAsignacionId().equals(7)));
        assertEquals("Lunes", r.get(0).getDia());
        verify(horarios, never()).findByGrupoEntrenamientoId(2);
    }

    private static HorarioEntrenamiento bloque(GrupoEntrenamiento g, int diaId, String dia, int hIni, int hFin) {
        DiaSemana d = new DiaSemana();
        d.setId(diaId);
        d.setDia(dia);
        Horario h = new Horario();
        h.setDia(d);
        h.setHoraInicio(LocalTime.of(hIni, 0));
        h.setHoraFin(LocalTime.of(hFin, 0));
        HorarioEntrenamiento he = new HorarioEntrenamiento();
        he.setHorario(h);
        he.setGrupoEntrenamiento(g);
        return he;
    }
}
