package com.varcal.cheermanager.Service.Evaluaciones.Rutina;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DeduccionDriverDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DeduccionRutinaDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DriverConstruccionDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.RegistroSubCriterioDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaResponseDTO;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.*;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Service.Evaluaciones.Rutina.Calculadoras.CalculadoraValorInicialMenosDrivers;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.*;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;

class EvaluacionRutinaServiceTest {

    EvaluacionRutinaRepository evalRepo = mock(EvaluacionRutinaRepository.class);
    RegistroSubCriterioRepository regRepo = mock(RegistroSubCriterioRepository.class);
    NivelCompetenciaRepository nivelRepo = mock(NivelCompetenciaRepository.class);
    SubCriterioRubricaRepository subRepo = mock(SubCriterioRubricaRepository.class);
    GrupoEntrenamientoRepository grupoRepo = mock(GrupoEntrenamientoRepository.class);
    TopeSeccionNivelRepository topeRepo = mock(TopeSeccionNivelRepository.class);
    DriverSubCriterioRepository driverRepo = mock(DriverSubCriterioRepository.class);
    EscalonDriverNivelRepository escalonRepo = mock(EscalonDriverNivelRepository.class);

    EvaluacionRutinaService service;
    NivelCompetencia nivel;
    SubCriterioRubrica ejecucion;

    @BeforeEach
    void init() {
        CalculadoraValorInicialMenosDrivers calc = new CalculadoraValorInicialMenosDrivers();
        ReflectionTestUtils.setField(calc, "topeSeccionRepo", topeRepo);
        service = new EvaluacionRutinaService(List.of(calc));
        ReflectionTestUtils.setField(service, "evaluacionRutinaRepo", evalRepo);
        ReflectionTestUtils.setField(service, "registroSubCriterioRepo", regRepo);
        ReflectionTestUtils.setField(service, "nivelCompetenciaRepo", nivelRepo);
        ReflectionTestUtils.setField(service, "subCriterioRepo", subRepo);
        ReflectionTestUtils.setField(service, "grupoEntrenamientoRepo", grupoRepo);
        ReflectionTestUtils.setField(service, "topeSeccionRepo", topeRepo);
        ReflectionTestUtils.setField(service, "driverRepo", driverRepo);
        ReflectionTestUtils.setField(service, "escalonRepo", escalonRepo);

        GrupoEntrenamiento g = new GrupoEntrenamiento();
        g.setId(1);
        g.setNombre("Grupo");
        when(grupoRepo.findById(1)).thenReturn(Optional.of(g));

        nivel = new NivelCompetencia();
        nivel.setId(5);
        nivel.setNombre("N1");
        nivel.setModalidad("Elite");
        nivel.setActivo(true);
        nivel.setPuntajeMaximo(new BigDecimal("50"));
        when(nivelRepo.findById(5)).thenReturn(Optional.of(nivel));

        ejecucion = new SubCriterioRubrica();
        ejecucion.setId(9);
        ejecucion.setNombre("Ejecucion Saltos");
        ejecucion.setTipoCalculo(SubCriterioRubrica.TipoCalculoSubCriterio.VALOR_INICIAL_MENOS_DRIVERS);
        when(subRepo.findById(9)).thenReturn(Optional.of(ejecucion));

        TopeSeccionNivel tope = new TopeSeccionNivel();
        tope.setOrden(1);
        tope.setValorPuntaje(new BigDecimal("2.00"));
        when(topeRepo.findByNivelIdAndSubCriterioIdOrderByOrdenDesc(5, 9)).thenReturn(List.of(tope));

        when(evalRepo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private EvaluacionRutinaDTO dto(RegistroSubCriterioDTO... regs) {
        EvaluacionRutinaDTO d = new EvaluacionRutinaDTO();
        d.setGrupoId(1);
        d.setNivelId(5);
        d.setFecha(LocalDate.now().minusDays(1));
        d.setEvento("Nacional");
        d.setCantidadAtletas(20);
        d.setRegistros(List.of(regs));
        return d;
    }

    private RegistroSubCriterioDTO reg(Integer subId, String driver, int nivelDed) {
        RegistroSubCriterioDTO r = new RegistroSubCriterioDTO();
        r.setSubCriterioId(subId);
        r.setPuntajeFinalManual(new BigDecimal("99")); // el cliente no manda el valor inicial
        if (driver != null) {
            DeduccionDriverDTO dd = new DeduccionDriverDTO();
            dd.setNombreDriver(driver);
            dd.setNivelDeduccion(nivelDed);
            r.setDeducciones(List.of(dd));
        }
        return r;
    }

    @Test
    void valorInicialSaleDeLaRubricaNoDelCliente() {
        EvaluacionRutinaResponseDTO r = service.previsualizar(dto(reg(9, null, 0)));
        assertEquals(0, new BigDecimal("2.00").compareTo(r.getPuntajeTotal()));
    }

    @Test
    void topeEspecialDeSincronizacionDeSaltosAceptaTildes() {
        EvaluacionRutinaResponseDTO r = service.previsualizar(dto(reg(9, "Sincronización", 3)));
        // 2.0 - min(0.3, 0.1) = 1.9
        assertEquals(0, new BigDecimal("1.90").compareTo(r.getPuntajeTotal()));
    }

    @Test
    void cierreCalculaPorcentajeYDeducciones() {
        EvaluacionRutinaDTO d = dto(reg(9, null, 0));
        DeduccionRutinaDTO c = new DeduccionRutinaDTO();
        c.setTipo("CAIDA");
        c.setCantidad(2);
        c.setPuntosUnitarios(new BigDecimal("0.50"));
        d.setDeducciones(List.of(c));
        EvaluacionRutinaResponseDTO r = service.previsualizar(d);
        assertEquals(0, new BigDecimal("4.00").compareTo(r.getPorcentaje()));
        assertEquals(0, new BigDecimal("1.00").compareTo(r.getDeduccionesTotal()));
        assertEquals(0, new BigDecimal("3.00").compareTo(r.getPuntajeFinal()));
        assertEquals(1, r.getDeducciones().size());
    }

    @Test
    void rechazaSubCriterioRepetido() {
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(reg(9, null, 0), reg(9, null, 0))));
    }

    @Test
    void rechazaSubCriterioNulo() {
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(reg(null, null, 0))));
    }

    @Test
    void rechazaSubCriterioQueNoAplicaAlNivel() {
        when(topeRepo.findByNivelIdAndSubCriterioIdOrderByOrdenDesc(5, 9)).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(reg(9, null, 0))));
    }

    @Test
    void rechazaFechaFuturaYNivelInactivo() {
        EvaluacionRutinaDTO futura = dto(reg(9, null, 0));
        futura.setFecha(LocalDate.now().plusDays(3));
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(futura));

        nivel.setActivo(false);
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(reg(9, null, 0))));
    }

    @Test
    void rechazaDriverRepetidoONivelDeDeduccionInvalido() {
        RegistroSubCriterioDTO r = reg(9, "Altura", 1);
        DeduccionDriverDTO otra = new DeduccionDriverDTO();
        otra.setNombreDriver("altura");
        otra.setNivelDeduccion(1);
        r.setDeducciones(List.of(r.getDeducciones().get(0), otra));
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(r)));
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(reg(9, "Altura", 7))));
    }

    @Test
    void rechazaDriverQueNoPerteneceAlSubCriterio() {
        RegistroSubCriterioDTO r = reg(9, null, 0);
        DriverConstruccionDTO dc = new DriverConstruccionDTO();
        dc.setDriverId(77);
        r.setDriversConstruccion(List.of(dc));
        when(driverRepo.findBySubCriterioId(9)).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class, () -> service.previsualizar(dto(r)));
    }

    @Test
    void registrarRechazaDuplicado() {
        when(evalRepo.existsByGrupoIdAndNivelIdAndFechaAndEventoIgnoreCase(eq(1), eq(5), any(), anyString())).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> service.registrar(dto(reg(9, null, 0))));
        verify(evalRepo, never()).save(any());
    }

    @Test
    void registrarGuardaElCierre() {
        EvaluacionRutinaResponseDTO r = service.registrar(dto(reg(9, null, 0)));
        verify(evalRepo).save(argThat(e -> e.getPuntajeFinal() != null
                && e.getPuntajeMaximo().compareTo(new BigDecimal("50")) == 0));
        assertNotNull(r.getPuntajeFinal());
    }
}
