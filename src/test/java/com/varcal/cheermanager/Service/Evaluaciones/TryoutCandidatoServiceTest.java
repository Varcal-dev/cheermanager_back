package com.varcal.cheermanager.Service.Evaluaciones;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Clubes.Interesado;
import com.varcal.cheermanager.Models.Evaluaciones.CriterioEvaluacion;
import com.varcal.cheermanager.Models.Evaluaciones.EvaluacionPlantilla;
import com.varcal.cheermanager.Models.Evaluaciones.EvaluacionPlantillaCriterio;
import com.varcal.cheermanager.Models.Evaluaciones.TryoutCandidato;
import com.varcal.cheermanager.Models.Evaluaciones.TryoutPuntaje;
import com.varcal.cheermanager.Service.Evaluaciones.TryoutCandidatoService.PuntajeEntrada;
import com.varcal.cheermanager.repository.Clubes.InteresadoRepository;
import com.varcal.cheermanager.repository.Evaluaciones.EvaluacionPlantillaCriterioRepository;
import com.varcal.cheermanager.repository.Evaluaciones.EvaluacionPlantillaRepository;
import com.varcal.cheermanager.repository.Evaluaciones.TryoutCandidatoRepository;
import com.varcal.cheermanager.repository.Evaluaciones.TryoutPuntajeRepository;

class TryoutCandidatoServiceTest {

    static final LocalDate FECHA = LocalDate.of(2026, 12, 20);
    final TryoutCandidatoRepository candidatos = mock(TryoutCandidatoRepository.class);
    final TryoutPuntajeRepository puntajes = mock(TryoutPuntajeRepository.class);
    final EvaluacionPlantillaRepository plantillas = mock(EvaluacionPlantillaRepository.class);
    final EvaluacionPlantillaCriterioRepository items = mock(EvaluacionPlantillaCriterioRepository.class);
    final InteresadoRepository interesados = mock(InteresadoRepository.class);
    final TryoutCandidatoService s = new TryoutCandidatoService(candidatos, puntajes, plantillas, items, interesados);
    Interesado ana;
    TryoutCandidato cand;
    final List<TryoutPuntaje> guardados = new ArrayList<>();

    static EvaluacionPlantillaCriterio item(int criterioId) {
        CriterioEvaluacion c = new CriterioEvaluacion();
        c.setId(criterioId);
        EvaluacionPlantillaCriterio pc = new EvaluacionPlantillaCriterio();
        pc.setCriterio(c);
        return pc;
    }

    @BeforeEach
    void preparar() {
        ana = new Interesado();
        ana.setId(5);
        ana.setEstado(Interesado.Estado.CONTACTADO);
        ana.setDeportistaNombre("Ana Gomez");
        ana.setContactoNombre("Rosa");
        ana.setContactoTelefono("300");
        cand = new TryoutCandidato();
        cand.setId(1);
        cand.setPlantillaId(9);
        cand.setInteresadoId(5);
        cand.setFecha(FECHA);
        when(plantillas.findById(9)).thenReturn(Optional.of(new EvaluacionPlantilla()));
        when(interesados.findById(5)).thenReturn(Optional.of(ana));
        when(candidatos.findById(1)).thenReturn(Optional.of(cand));
        when(candidatos.save(any(TryoutCandidato.class))).thenAnswer(a -> a.getArgument(0));
        when(items.findByPlantillaIdOrderByOrdenAsc(9)).thenReturn(List.of(item(100), item(101)));
        when(puntajes.findByCandidatoId(1)).thenAnswer(a -> guardados);
        when(puntajes.save(any(TryoutPuntaje.class))).thenAnswer(a -> {
            guardados.add(a.getArgument(0));
            return a.getArgument(0);
        });
    }

    @Test
    void noSeAgregaUnInteresadoCerradoNiRepetido() {
        ana.setEstado(Interesado.Estado.INSCRITO);
        assertThrows(IllegalArgumentException.class, () -> s.agregar(9, 5, FECHA));
        ana.setEstado(Interesado.Estado.NUEVO);
        when(candidatos.existsByPlantillaIdAndInteresadoIdAndFecha(9, 5, FECHA)).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> s.agregar(9, 5, FECHA));
    }

    @Test
    void puntajesSoloDeCriteriosDeLaPlantillaYDeCeroADiez() {
        assertThrows(IllegalArgumentException.class, () -> s.guardarPuntajes(1, List.of(new PuntajeEntrada(999, 5))));
        assertThrows(IllegalArgumentException.class, () -> s.guardarPuntajes(1, List.of(new PuntajeEntrada(100, 11))));
        s.guardarPuntajes(1, List.of(new PuntajeEntrada(100, 8)));
        assertEquals(1, guardados.size());
    }

    @Test
    void noSeDecideConLaEvaluacionIncompleta() {
        s.guardarPuntajes(1, List.of(new PuntajeEntrada(100, 8)));
        var e = assertThrows(IllegalArgumentException.class, () -> s.decidir(1, "APROBADO", null));
        assertTrue(e.getMessage().contains("Faltan criterios"));
    }

    @Test
    void aprobarDejaAlInteresadoListoParaConvertir() {
        s.guardarPuntajes(1, List.of(new PuntajeEntrada(100, 8), new PuntajeEntrada(101, 9)));
        s.decidir(1, "aprobado", "Muy buena base");
        assertEquals("APROBADO", cand.getDecision());
        assertEquals(Interesado.Estado.ASISTIO, ana.getEstado());
        // ya con decision no se vuelve a decidir ni se cambian los puntajes
        assertThrows(IllegalArgumentException.class, () -> s.decidir(1, "RECHAZADO", null));
        assertThrows(IllegalArgumentException.class, () -> s.guardarPuntajes(1, List.of(new PuntajeEntrada(100, 1))));
    }

    @Test
    void rechazarDescartaAlInteresadoConLaNota() {
        s.guardarPuntajes(1, List.of(new PuntajeEntrada(100, 2), new PuntajeEntrada(101, 3)));
        s.decidir(1, "RECHAZADO", "Sin experiencia");
        assertEquals(Interesado.Estado.DESCARTADO, ana.getEstado());
        assertTrue(ana.getNotas().contains("Sin experiencia"));
    }

    @Test
    void elRankingPoneAntesALosCompletosAunqueTenganMenorPromedio() {
        TryoutCandidato b = new TryoutCandidato();
        b.setId(2);
        b.setPlantillaId(9);
        b.setInteresadoId(6);
        b.setFecha(FECHA);
        Interesado bea = new Interesado();
        bea.setId(6);
        bea.setDeportistaNombre("Bea Ruiz");
        bea.setContactoNombre("Luz");
        bea.setContactoTelefono("301");
        when(candidatos.findByPlantillaIdAndFecha(9, FECHA)).thenReturn(List.of(cand, b));
        when(interesados.findAllById(any())).thenReturn(List.of(ana, bea));
        TryoutPuntaje p1 = new TryoutPuntaje();
        p1.setCandidatoId(1); p1.setCriterioId(100); p1.setPuntaje(10);   // Ana: 1 de 2 criterios, promedio 10
        TryoutPuntaje p2 = new TryoutPuntaje();
        p2.setCandidatoId(2); p2.setCriterioId(100); p2.setPuntaje(6);    // Bea: completa, promedio 7
        TryoutPuntaje p3 = new TryoutPuntaje();
        p3.setCandidatoId(2); p3.setCriterioId(101); p3.setPuntaje(8);
        when(puntajes.findByCandidatoIdIn(any())).thenReturn(List.of(p1, p2, p3));

        var filas = s.listar(9, FECHA);

        assertEquals("Bea Ruiz", filas.get(0).nombre());
        assertTrue(filas.get(0).completo());
        assertEquals("Ana Gomez", filas.get(1).nombre());
        assertFalse(filas.get(1).completo());
    }
}
