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

/** Membresias de grupo: fechas, duplicados, cruce de horario / plan y cierre sin borrar el historial. */
class GrupoEntrenamientoServiceTest {

    GrupoEntrenamientoRepository grupos = mock(GrupoEntrenamientoRepository.class);
    DeportistaPerteneceGrupoRepository membresias = mock(DeportistaPerteneceGrupoRepository.class);
    DeportistaRepository deportistas = mock(DeportistaRepository.class);
    GrupoEntrenadorRepository asignaciones = mock(GrupoEntrenadorRepository.class);
    HorarioEntrenamientoRepository horarios = mock(HorarioEntrenamientoRepository.class);
    InscripcionRepository inscripciones = mock(InscripcionRepository.class);
    EntrenadorRepository entrenadores = mock(EntrenadorRepository.class);
    GrupoEntrenamientoService servicio;

    GrupoEntrenamiento grupoA = grupo(1, "Peewee");
    GrupoEntrenamiento grupoB = grupo(2, "Junior");
    Deportista ana = new Deportista();

    @BeforeEach
    void preparar() {
        servicio = new GrupoEntrenamientoService();
        Fakes.inyectar(servicio, "grupoEntrenamientoRepository", grupos);
        Fakes.inyectar(servicio, "deportistaPerteneceGrupoRepository", membresias);
        Fakes.inyectar(servicio, "deportistaRepository", deportistas);
        Fakes.inyectar(servicio, "horarioEntrenamientoRepository", horarios);
        Fakes.inyectar(servicio, "inscripcionRepository", inscripciones);

        ana.setId(10);
        when(grupos.findById(1)).thenReturn(Optional.of(grupoA));
        when(grupos.findById(2)).thenReturn(Optional.of(grupoB));
        when(grupos.findAll()).thenReturn(List.of(grupoA, grupoB));
        when(deportistas.findById(10)).thenReturn(Optional.of(ana));
    }

    private static GrupoEntrenamiento grupo(int id, String nombre) {
        GrupoEntrenamiento g = new GrupoEntrenamiento();
        g.setId(id);
        g.setNombre(nombre);
        return g;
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

    private void anaYaEstaEnElGrupoA() {
        when(membresias.gruposVigentesPorDeportista()).thenReturn(List.<Object[]>of(new Object[] { 10, "Peewee", 1 }));
    }

    @Test
    void laFechaDeInicioNoPuedeSerFutura() {
        LocalDate manana = SuscripcionService.hoy().plusDays(1);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> servicio.agregarDeportistaAGrupo(10, 1, null, manana));
        assertTrue(e.getMessage().contains("futura"), e.getMessage());
        verify(membresias, never()).save(any(DeportistaPerteneceGrupo.class));
    }

    @Test
    void noSePuedeAgregarDosVecesAlMismoGrupo() {
        when(membresias.existsByDeportistaIdAndGrupoIdAndFechaFinIsNull(10, 1)).thenReturn(true);
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.agregarDeportistaAGrupo(10, 1, null));
        assertEquals("El deportista ya pertenece a este grupo", e.getMessage());
    }

    @Test
    void agregarAGrupoODeportistaInexistenteFalla() {
        assertThrows(RuntimeException.class, () -> servicio.agregarDeportistaAGrupo(10, 99, null));
        assertThrows(RuntimeException.class, () -> servicio.agregarDeportistaAGrupo(99, 1, null));
        verify(membresias, never()).save(any(DeportistaPerteneceGrupo.class));
    }

    @Test
    void agregarCreaUnaMembresiaActivaDesdeHoySiNoSeIndicaFecha() {
        String r = servicio.agregarDeportistaAGrupo(10, 1, null);
        assertEquals("Deportista agregado correctamente al grupo", r);

        ArgumentCaptor<DeportistaPerteneceGrupo> c = ArgumentCaptor.forClass(DeportistaPerteneceGrupo.class);
        verify(membresias).save(c.capture());
        assertEquals(SuscripcionService.hoy(), c.getValue().getFechaInicio());
        assertNull(c.getValue().getFechaFin(), "fechaFin null = membresia activa");
        assertSame(grupoA, c.getValue().getGrupo());
        assertSame(ana, c.getValue().getDeportista());
    }

    @Test
    void unGrupoLlenoSePuedeAgregarYSoloDevuelveUnAviso() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(1);
        grupoA.setCategoriaNivel(cat);
        when(membresias.findByGrupoIdAndFechaFinIsNull(1)).thenReturn(List.of(new DeportistaPerteneceGrupo()));

        String r = servicio.agregarDeportistaAGrupo(10, 1, null);

        assertTrue(r.startsWith("Deportista agregado al grupo. Aviso:") && r.contains("Cupo lleno (1/1)"), r);
        verify(membresias).save(any(DeportistaPerteneceGrupo.class));   // no se bloquea: decide el entrenador/director
    }

    @Test
    void sinElPermisoDeSuperarElCupoUnGrupoLlenoRechazaElAlta() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(1);
        grupoA.setCategoriaNivel(cat);
        when(membresias.findByGrupoIdAndFechaFinIsNull(1)).thenReturn(List.of(new DeportistaPerteneceGrupo()));

        RuntimeException e = assertThrows(RuntimeException.class,
                () -> servicio.agregarDeportistaAGrupo(10, 1, null, null, false));
        assertTrue(e.getMessage().contains("(1/1)") && e.getMessage().contains("administrador"), e.getMessage());
        verify(membresias, never()).save(any(DeportistaPerteneceGrupo.class));

        // con el permiso, el mismo alta pasa (con aviso)
        String r = servicio.agregarDeportistaAGrupo(10, 1, null, null, true);
        assertTrue(r.contains("Cupo lleno (1/1)"), r);
    }

    @Test
    void sinElPermisoUnGrupoConCupoLibreSeAgregaNormalmente() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(5);
        grupoA.setCategoriaNivel(cat);
        when(membresias.findByGrupoIdAndFechaFinIsNull(1)).thenReturn(List.of(new DeportistaPerteneceGrupo()));

        assertEquals("Deportista agregado correctamente al grupo",
                servicio.agregarDeportistaAGrupo(10, 1, null, null, false));
    }

    @Test
    void unDeportistaFueraDelRangoDeAnoSeAgregaConAviso() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setAñoNacimientoMin(2012);
        grupoA.setCategoriaNivel(cat);
        Persona p = new Persona();
        p.setFechaNacimiento(LocalDate.of(2009, 5, 1));
        ana.setPersona(p);

        String r = servicio.agregarDeportistaAGrupo(10, 1, null);

        assertTrue(r.contains("Aviso:") && r.contains("2009") && r.contains("fuera del rango"), r);
        verify(membresias).save(any(DeportistaPerteneceGrupo.class));
    }

    @Test
    void elCupoPropioDelGrupoPrevaleceSobreElDeLaCategoria() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(50);                 // la categoria dejaria pasar...
        grupoA.setCategoriaNivel(cat);
        grupoA.setCupoMaximo(1);                // ...pero este grupo solo admite 1
        when(membresias.findByGrupoIdAndFechaFinIsNull(1)).thenReturn(List.of(new DeportistaPerteneceGrupo()));

        String r = servicio.agregarDeportistaAGrupo(10, 1, null);

        assertTrue(r.contains("Aviso:") && r.contains("Cupo lleno (1/1)"), r);
        verify(membresias).save(any(DeportistaPerteneceGrupo.class));   // sigue sin bloquear
    }

    @Test
    void unCupoPropioMayorQueElDeLaCategoriaNoAvisa() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(1);
        grupoA.setCategoriaNivel(cat);
        grupoA.setCupoMaximo(10);
        when(membresias.findByGrupoIdAndFechaFinIsNull(1)).thenReturn(List.of(new DeportistaPerteneceGrupo()));

        assertEquals("Deportista agregado correctamente al grupo", servicio.agregarDeportistaAGrupo(10, 1, null));
    }

    @Test
    void sinCupoPropioSeUsaElDeLaCategoriaYSinNingunoNoHayLimite() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(7);
        grupoA.setCategoriaNivel(cat);
        assertEquals(7, GrupoEntrenamientoService.cupoMaximoDe(grupoA));
        grupoA.setCupoMaximo(12);
        assertEquals(12, GrupoEntrenamientoService.cupoMaximoDe(grupoA));
        grupoA.setCupoMaximo(null);
        grupoA.setCategoriaNivel(null);
        assertNull(GrupoEntrenamientoService.cupoMaximoDe(grupoA));
    }

    @Test
    void conCupoDisponibleNoHayAviso() {
        CategoriaNivel cat = new CategoriaNivel();
        cat.setCantidadMax(5);
        grupoA.setCategoriaNivel(cat);
        assertEquals("Deportista agregado correctamente al grupo", servicio.agregarDeportistaAGrupo(10, 1, null));
    }

    @Test
    void agregarConFechaPasadaLaRespeta() {
        LocalDate hace = LocalDate.of(2026, 1, 15);
        servicio.agregarDeportistaAGrupo(10, 1, null, hace);
        ArgumentCaptor<DeportistaPerteneceGrupo> c = ArgumentCaptor.forClass(DeportistaPerteneceGrupo.class);
        verify(membresias).save(c.capture());
        assertEquals(hace, c.getValue().getFechaInicio());
    }

    @Test
    void unGrupoQueCruzaElHorarioDeOtroDelDeportistaSeRechaza() {
        anaYaEstaEnElGrupoA();
        when(horarios.findAll()).thenReturn(List.of(
                bloque(grupoA, 1, "Lunes", 17, 19),
                bloque(grupoB, 1, "Lunes", 18, 20)));

        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.agregarDeportistaAGrupo(10, 2, null));
        assertTrue(e.getMessage().contains("se cruza") && e.getMessage().contains("Peewee"), e.getMessage());
        verify(membresias, never()).save(any(DeportistaPerteneceGrupo.class));
    }

    @Test
    void unGrupoQueExcedeLasSesionesDelPlanSeRechaza() {
        anaYaEstaEnElGrupoA();
        when(horarios.findAll()).thenReturn(List.of(
                bloque(grupoA, 1, "Lunes", 17, 19),
                bloque(grupoB, 3, "Miércoles", 17, 19)));
        PlanPago plan = new PlanPago();
        plan.setSesionesSemanales(1);
        Inscripcion insc = new Inscripcion();
        insc.setDeportista(ana);
        insc.setPlanMensualidad(plan);
        when(inscripciones.findByEstadoAndPlanMensualidadIsNotNull(Inscripcion.EstadoInscripcion.Activa))
                .thenReturn(List.of(insc));

        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.agregarDeportistaAGrupo(10, 2, null));
        assertTrue(e.getMessage().contains("permite 1 sesión"), e.getMessage());
    }

    @Test
    void conHorariosSinCruceYPlanSuficienteSePuedeEstarEnDosGrupos() {
        anaYaEstaEnElGrupoA();
        when(horarios.findAll()).thenReturn(List.of(
                bloque(grupoA, 1, "Lunes", 17, 19),
                bloque(grupoB, 3, "Miércoles", 17, 19)));
        PlanPago plan = new PlanPago();
        plan.setSesionesSemanales(2);
        Inscripcion insc = new Inscripcion();
        insc.setDeportista(ana);
        insc.setPlanMensualidad(plan);
        when(inscripciones.findByEstadoAndPlanMensualidadIsNotNull(Inscripcion.EstadoInscripcion.Activa))
                .thenReturn(List.of(insc));

        servicio.agregarDeportistaAGrupo(10, 2, null);
        verify(membresias).save(any(DeportistaPerteneceGrupo.class));
    }

    @Test
    void quitarCierraLaMembresiaConFechaFinDeHoyYNoLaBorra() {
        DeportistaPerteneceGrupo m = new DeportistaPerteneceGrupo();
        m.setFechaInicio(LocalDate.of(2026, 1, 1));
        when(membresias.findByGrupoIdAndDeportistaIdAndFechaFinIsNull(1, 10)).thenReturn(Optional.of(m));

        servicio.quitarDeportistaDeGrupo(1, 10);

        assertEquals(SuscripcionService.hoy(), m.getFechaFin());
        verify(membresias).save(m);
        verify(membresias, never()).delete(any());
        verify(membresias, never()).deleteById(any());
    }

    @Test
    void quitarAQuienNoPerteneceFalla() {
        when(membresias.findByGrupoIdAndDeportistaIdAndFechaFinIsNull(1, 10)).thenReturn(Optional.empty());
        assertThrows(RuntimeException.class, () -> servicio.quitarDeportistaDeGrupo(1, 10));
    }

    @Test
    void corregirLaFechaDeInicioExigeFechaYNoAceptaFuturas() {
        assertThrows(RuntimeException.class, () -> servicio.corregirFechaInicio(1, 10, null));
        assertThrows(RuntimeException.class,
                () -> servicio.corregirFechaInicio(1, 10, SuscripcionService.hoy().plusDays(1)));
    }

    @Test
    void corregirLaFechaDeInicioActualizaLaMembresiaVigente() {
        DeportistaPerteneceGrupo m = new DeportistaPerteneceGrupo();
        m.setFechaInicio(LocalDate.of(2026, 3, 1));
        when(membresias.findByGrupoIdAndDeportistaIdAndFechaFinIsNull(1, 10)).thenReturn(Optional.of(m));
        servicio.corregirFechaInicio(1, 10, LocalDate.of(2026, 2, 1));
        assertEquals(LocalDate.of(2026, 2, 1), m.getFechaInicio());
        verify(membresias).save(m);
    }
}
