package com.varcal.cheermanager.Service.Dashboard;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.DTO.Dashboard.ResumenHorariosDTO;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.repository.Horario_Asistencia.AsistenciaRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

class DashboardHorariosServiceTest {

    private static Deportista dep(int id, String nombre) {
        Persona p = new Persona();
        p.setNombre(nombre);
        p.setApellidos("X");
        Deportista d = new Deportista();
        d.setId(id);
        d.setPersona(p);
        return d;
    }

    @Test
    void calculaConDosConsultasAgregadasYLaReglaUnicaDeAsistencia() {
        AsistenciaRepository asist = mock(AsistenciaRepository.class);
        GrupoEntrenamientoRepository grupos = mock(GrupoEntrenamientoRepository.class);
        DeportistaRepository deps = mock(DeportistaRepository.class);
        GrupoEntrenamiento g1 = new GrupoEntrenamiento();
        g1.setId(1);
        g1.setNombre("Alpha");
        GrupoEntrenamiento g2 = new GrupoEntrenamiento();
        g2.setId(2);
        g2.setNombre("Vacio");
        when(grupos.findAll()).thenReturn(List.of(g1, g2));
        when(deps.findByFiltros(any(), any(), any())).thenReturn(List.of(dep(10, "Ana"), dep(11, "Bea")));
        // grupo 1: 3 presentes, 1 tarde, 2 justificados (fuera), 4 ausentes -> 4 de 8 = 50 %
        when(asist.conteoPorGrupoYEstado(any(), any())).thenReturn(List.of(
                new Object[] { 1, "Presente", 3L }, new Object[] { 1, "Tarde", 1L },
                new Object[] { 1, "Justificado", 2L }, new Object[] { 1, "Ausente", 4L }));
        // Ana: 1 de 4 (riesgo); Bea: 4 de 4 + 5 justificados (no riesgo)
        when(asist.conteoPorDeportistaYEstado(any(), any())).thenReturn(List.of(
                new Object[] { 10, "Presente", 1L }, new Object[] { 10, "Ausente", 3L },
                new Object[] { 11, "Presente", 3L }, new Object[] { 11, "Tarde", 1L }, new Object[] { 11, "Justificado", 5L }));

        DashboardHorariosService s = new DashboardHorariosService();
        ReflectionTestUtils.setField(s, "asistenciaRepository", asist);
        ReflectionTestUtils.setField(s, "grupoEntrenamientoRepository", grupos);
        ReflectionTestUtils.setField(s, "deportistaRepository", deps);

        ResumenHorariosDTO r = s.obtenerResumen(30);

        assertEquals(1, r.getAsistenciaPorGrupo().size(), "el grupo sin registros se omite");
        assertEquals(50.0, r.getAsistenciaPorGrupo().get(0).getPorcentaje(), 1e-9);
        assertEquals(1, r.getDeportistasEnRiesgo().size());
        assertEquals("Ana X", r.getDeportistasEnRiesgo().get(0).getNombreCompleto());
        assertEquals(25.0, r.getDeportistasEnRiesgo().get(0).getPorcentaje(), 1e-9);
        assertEquals(62.5, r.getPorcentajeAsistenciaGeneral(), 1e-9); // 5 de 8
        verify(asist, never()).contarPorDeportistaYEstadoEnRango(any(), any(), any(), any());
        verify(asist, never()).contarPorGrupoYEstadoEnRango(any(), any(), any(), any());
        verify(asist, times(1)).conteoPorGrupoYEstado(any(), any());
        verify(asist, times(1)).conteoPorDeportistaYEstado(any(), any());
    }
}
