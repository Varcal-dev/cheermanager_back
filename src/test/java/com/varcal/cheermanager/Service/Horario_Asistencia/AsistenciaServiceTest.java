package com.varcal.cheermanager.Service.Horario_Asistencia;

import static org.junit.jupiter.api.Assertions.*;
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

import com.varcal.cheermanager.DTO.Horario_Asistencia.AsistenciaDTO;
import com.varcal.cheermanager.DTO.Horario_Asistencia.AsistenciaResponseDTO;
import com.varcal.cheermanager.DTO.Horario_Asistencia.RegistroAsistenciaMasivoDTO;
import com.varcal.cheermanager.Models.Horario_Asistencia.Asistencia;
import com.varcal.cheermanager.Models.Horario_Asistencia.EstadoAsistencia;
import com.varcal.cheermanager.Models.Horario_Asistencia.Horario;
import com.varcal.cheermanager.Models.Org_dep.DiaSemana;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.repository.Horario_Asistencia.AsistenciaRepository;
import com.varcal.cheermanager.repository.Horario_Asistencia.EstadoAsistenciaRepository;
import com.varcal.cheermanager.repository.Horario_Asistencia.HorarioRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Toma de lista: solo en dias del horario, sin duplicados, y un error de digitacion no tumba el lote. */
class AsistenciaServiceTest {

    static final LocalDate LUNES = LocalDate.of(2026, 12, 7);
    static final LocalDate MARTES = LocalDate.of(2026, 12, 8);

    AsistenciaRepository asistencias = mock(AsistenciaRepository.class);
    HorarioRepository horarios = mock(HorarioRepository.class);
    EstadoAsistenciaRepository estados = mock(EstadoAsistenciaRepository.class);
    DeportistaRepository deportistas = mock(DeportistaRepository.class);
    AsistenciaService servicio;
    Horario horarioLunes;
    EstadoAsistencia presente;

    @BeforeEach
    void preparar() {
        servicio = new AsistenciaService();
        Fakes.inyectar(servicio, "asistenciaRepository", asistencias);
        Fakes.inyectar(servicio, "horarioRepository", horarios);
        Fakes.inyectar(servicio, "estadoAsistenciaRepository", estados);
        Fakes.inyectar(servicio, "deportistaRepository", deportistas);

        DiaSemana lunes = new DiaSemana();
        lunes.setId(1);
        lunes.setDia("Lunes");
        horarioLunes = new Horario();
        horarioLunes.setId(3);
        horarioLunes.setDia(lunes);
        when(horarios.findById(3)).thenReturn(Optional.of(horarioLunes));

        presente = new EstadoAsistencia();
        presente.setId(1);
        presente.setEstado("Presente");
        when(estados.findById(1)).thenReturn(Optional.of(presente));

        when(deportistas.findById(10)).thenReturn(Optional.of(deportista(10, "Ana", "Perez")));
        when(deportistas.findById(11)).thenReturn(Optional.of(deportista(11, "Luis", "Gomez")));
        when(asistencias.findByDeportistaIdAndHorarioIdAndFecha(any(), any(), any())).thenReturn(Optional.empty());
        when(asistencias.save(any(Asistencia.class))).thenAnswer(a -> a.getArgument(0));
    }

    private static Deportista deportista(int id, String nombre, String apellidos) {
        Persona p = new Persona();
        p.setNombre(nombre);
        p.setApellidos(apellidos);
        Deportista d = new Deportista();
        d.setId(id);
        d.setPersona(p);
        return d;
    }

    private static AsistenciaDTO dto(int deportistaId, LocalDate fecha) {
        AsistenciaDTO d = new AsistenciaDTO();
        d.setDeportistaId(deportistaId);
        d.setHorarioId(3);
        d.setFecha(fecha);
        d.setEstadoAsistenciaId(1);
        return d;
    }

    private static RegistroAsistenciaMasivoDTO.RegistroIndividual reg(int deportistaId, int estadoId) {
        RegistroAsistenciaMasivoDTO.RegistroIndividual r = new RegistroAsistenciaMasivoDTO.RegistroIndividual();
        r.setDeportistaId(deportistaId);
        r.setEstadoAsistenciaId(estadoId);
        return r;
    }

    private static RegistroAsistenciaMasivoDTO lote(LocalDate fecha, RegistroAsistenciaMasivoDTO.RegistroIndividual... regs) {
        RegistroAsistenciaMasivoDTO l = new RegistroAsistenciaMasivoDTO();
        l.setHorarioId(3);
        l.setFecha(fecha);
        l.setRegistros(List.of(regs));
        return l;
    }

    @Test
    void registrarEnUnDiaQueNoEsDelHorarioSeRechaza() {
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.registrar(dto(10, MARTES)));
        assertTrue(e.getMessage().contains("lunes"), e.getMessage());
        verify(asistencias, never()).save(any(Asistencia.class));
    }

    @Test
    void noSeRegistraAsistenciaDeUnaFechaFutura() {
        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        LocalDate lunesFuturo = hoy.plusDays(14);
        while (lunesFuturo.getDayOfWeek() != java.time.DayOfWeek.MONDAY) {
            lunesFuturo = lunesFuturo.plusDays(1);
        }
        LocalDate f = lunesFuturo;
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.registrar(dto(10, f)));
        assertTrue(e.getMessage().contains("futura"), e.getMessage());
        verify(asistencias, never()).save(any(Asistencia.class));
    }

    @Test
    void unDeportistaRetiradoNoRecibeAsistencia() {
        Deportista retirado = deportista(12, "Eva", "Rios");
        com.varcal.cheermanager.Models.Personas.EstadoPersona ep = new com.varcal.cheermanager.Models.Personas.EstadoPersona();
        ep.setEstado("Retirado");
        retirado.setEstado(ep);
        when(deportistas.findById(12)).thenReturn(Optional.of(retirado));
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.registrar(dto(12, LUNES)));
        assertTrue(e.getMessage().contains("retirado"), e.getMessage());
        verify(asistencias, never()).save(any(Asistencia.class));
    }

    @Test
    void elPorcentajeCuentaTardeYDejaFueraLosJustificados() {
        when(asistencias.countByDeportistaIdAndFechaBetween(10, LUNES, MARTES)).thenReturn(10L);
        when(asistencias.contarPorDeportistaYEstadoEnRango(10, LUNES, MARTES, "Justificado")).thenReturn(2L);
        when(asistencias.contarPorDeportistaYEstadoEnRango(10, LUNES, MARTES, "Presente")).thenReturn(5L);
        when(asistencias.contarPorDeportistaYEstadoEnRango(10, LUNES, MARTES, "Tarde")).thenReturn(1L);
        assertEquals(75.0, servicio.calcularPorcentajeAsistencia(10, LUNES, MARTES), 1e-9); // 6 de 8
    }

    @Test
    void registrarSinFechaSePideLaFecha() {
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.registrar(dto(10, null)));
        assertEquals("Indica la fecha del entrenamiento", e.getMessage());
    }

    @Test
    void registrarCreaElRegistroYDevuelveElNombreCompleto() {
        AsistenciaResponseDTO r = servicio.registrar(dto(10, LUNES));
        assertEquals("Ana Perez", r.getNombreDeportista());
        assertEquals("Presente", r.getEstadoAsistencia());
        assertEquals(LUNES, r.getFecha());
    }

    @Test
    void registrarDeNuevoCorrigeElRegistroExistenteEnVezDeDuplicar() {
        EstadoAsistencia ausente = new EstadoAsistencia();
        ausente.setId(2);
        ausente.setEstado("Ausente");
        Asistencia existente = new Asistencia();
        existente.setId(77);
        existente.setEstadoAsistencia(ausente);
        when(asistencias.findByDeportistaIdAndHorarioIdAndFecha(10, 3, LUNES)).thenReturn(Optional.of(existente));

        AsistenciaResponseDTO r = servicio.registrar(dto(10, LUNES));

        assertEquals(77, r.getId(), "debe reutilizar la fila existente");
        assertEquals("Presente", r.getEstadoAsistencia());
    }

    @Test
    void registrarConDeportistaHorarioOEstadoInexistentesFalla() {
        assertThrows(RuntimeException.class, () -> servicio.registrar(dto(99, LUNES)));
        AsistenciaDTO sinHorario = dto(10, LUNES);
        sinHorario.setHorarioId(99);
        assertThrows(RuntimeException.class, () -> servicio.registrar(sinHorario));
        AsistenciaDTO sinEstado = dto(10, LUNES);
        sinEstado.setEstadoAsistenciaId(99);
        assertThrows(RuntimeException.class, () -> servicio.registrar(sinEstado));
    }

    @Test
    void elLoteConUnaFechaQueNoEsDelHorarioSeRechazaCompleto() {
        assertThrows(RuntimeException.class, () -> servicio.registrarMasivo(lote(MARTES, reg(10, 1), reg(11, 1))));
        verify(asistencias, never()).save(any(Asistencia.class));
    }

    @Test
    void unErrorEnUnDeportistaNoDetieneElRestoDelLote() {
        AsistenciaService.ResultadoRegistroMasivo r = servicio.registrarMasivo(
                lote(LUNES, reg(10, 1), reg(99, 1), reg(11, 1), reg(10, 55)));

        assertEquals(2, r.getRegistrados().size());
        assertEquals(List.of(10, 11), r.getRegistrados().stream().map(AsistenciaResponseDTO::getDeportistaId).toList());
        assertEquals(2, r.getErrores().size());
        assertTrue(r.getErrores().get(99).contains("Deportista no encontrado"), r.getErrores().get(99));
        assertTrue(r.getErrores().get(10).contains("Estado de asistencia no encontrado"), r.getErrores().get(10));
    }

    @Test
    void elPeriodoDebeTenerAmbasFechasEnOrdenYNoPasarDeUnAno() {
        assertThrows(RuntimeException.class, () -> AsistenciaService.validarPeriodo(null, LUNES));
        assertThrows(RuntimeException.class, () -> AsistenciaService.validarPeriodo(LUNES, null));
        assertThrows(RuntimeException.class, () -> AsistenciaService.validarPeriodo(MARTES, LUNES));
        assertDoesNotThrow(() -> AsistenciaService.validarPeriodo(LUNES, LUNES));
        // 366 dias contando ambos extremos es el maximo
        assertDoesNotThrow(() -> AsistenciaService.validarPeriodo(LUNES, LUNES.plusDays(365)));
        assertThrows(RuntimeException.class, () -> AsistenciaService.validarPeriodo(LUNES, LUNES.plusDays(366)));
    }

    @Test
    void listarPorRangoValidaElPeriodoAntesDeConsultar() {
        assertThrows(RuntimeException.class, () -> servicio.listarPorGrupoYRango(1, MARTES, LUNES));
        verify(asistencias, never()).findByGrupoIdAndFechaBetween(any(), any(), any());
    }

    @Test
    void elPorcentajeEsPresentesSobreElTotalYCeroSinRegistros() {
        when(asistencias.countByDeportistaIdAndFechaBetween(10, LUNES, MARTES)).thenReturn(0L);
        assertEquals(0.0, servicio.calcularPorcentajeAsistencia(10, LUNES, MARTES));

        when(asistencias.countByDeportistaIdAndFechaBetween(10, LUNES, MARTES)).thenReturn(8L);
        when(asistencias.contarPorDeportistaYEstadoEnRango(10, LUNES, MARTES, "Presente")).thenReturn(6L);
        assertEquals(75.0, servicio.calcularPorcentajeAsistencia(10, LUNES, MARTES), 1e-9);
    }

    @Test
    void listarPorDeportistaInexistenteYEliminarInexistenteFallan() {
        when(deportistas.existsById(404)).thenReturn(false);
        assertThrows(RuntimeException.class, () -> servicio.listarPorDeportista(404));
        when(asistencias.existsById(404)).thenReturn(false);
        assertThrows(RuntimeException.class, () -> servicio.eliminar(404));
        verify(asistencias, never()).deleteById(any());

        when(asistencias.existsById(5)).thenReturn(true);
        servicio.eliminar(5);
        verify(asistencias).deleteById(5);
    }
}
