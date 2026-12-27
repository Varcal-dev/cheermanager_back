package com.varcal.cheermanager.Service.Evaluaciones.Rutina;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.RegistroSubCriterioDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaResponseDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaResponseDTO.RegistroSubCriterioResponseDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DriverConstruccionDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DeduccionDriverDTO;
import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaResponseDTO.DeduccionResultadoDTO;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.DriverSubCriterio;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.EvaluacionRutina;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.EvaluacionRutinaDeduccion;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.EscalonDriverNivel;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.NivelCompetencia;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.RegistroSubCriterio;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.SubCriterioRubrica;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Service.Evaluaciones.Rutina.Calculadoras.CalculadoraSubCriterio;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.DriverSubCriterioRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.EscalonDriverNivelRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.EvaluacionRutinaRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.TopeSeccionNivelRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.NivelCompetenciaRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.RegistroSubCriterioRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Rutina.SubCriterioRubricaRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;

@Service
public class EvaluacionRutinaService {

    @Autowired
    private EvaluacionRutinaRepository evaluacionRutinaRepo;

    @Autowired
    private RegistroSubCriterioRepository registroSubCriterioRepo;

    @Autowired
    private NivelCompetenciaRepository nivelCompetenciaRepo;

    @Autowired
    private SubCriterioRubricaRepository subCriterioRepo;

    @Autowired
    private GrupoEntrenamientoRepository grupoEntrenamientoRepo;

    @Autowired
    private TopeSeccionNivelRepository topeSeccionRepo;

    @Autowired
    private DriverSubCriterioRepository driverRepo;

    @Autowired
    private EscalonDriverNivelRepository escalonRepo;

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    // Mapa tipoCalculo → calculadora. Spring inyecta la lista de todas las
    // CalculadoraSubCriterio del contexto y la indexamos por tipo.
    private final Map<SubCriterioRubrica.TipoCalculoSubCriterio, CalculadoraSubCriterio> calculadoras;

    @Autowired
    public EvaluacionRutinaService(List<CalculadoraSubCriterio> listaCalculadoras) {
        calculadoras = new EnumMap<>(SubCriterioRubrica.TipoCalculoSubCriterio.class);
        listaCalculadoras.forEach(c -> calculadoras.put(c.getTipo(), c));
    }

    // Resultado en memoria de correr las calculadoras sobre un DTO, sin tocar
    // la base de datos. Tanto registrar() como previsualizar() parten de acá
    // — la única diferencia es si el resultado se persiste o no.
    private static class ResultadoCalculo {
        GrupoEntrenamiento grupo;
        NivelCompetencia nivel;
        List<RegistroSubCriterio> registros;
        BigDecimal total;
        CierreRutina.Cierre cierre;
    }

    private ResultadoCalculo calcular(EvaluacionRutinaDTO dto) {
        GrupoEntrenamiento grupo = grupoEntrenamientoRepo.findById(dto.getGrupoId())
                .orElseThrow(() -> new RuntimeException(
                        "Grupo de entrenamiento no encontrado con ID: " + dto.getGrupoId()));

        NivelCompetencia nivel = nivelCompetenciaRepo.findById(dto.getNivelId())
                .orElseThrow(() -> new RuntimeException(
                        "Nivel de competencia no encontrado con ID: " + dto.getNivelId()));

        if (dto.getFecha().isAfter(LocalDate.now(BOGOTA))) {
            throw new IllegalArgumentException("La fecha de la evaluacion no puede ser futura.");
        }
        if (!Boolean.TRUE.equals(nivel.getActivo())) {
            throw new IllegalArgumentException("El nivel de competencia " + nivel.getNombre() + " esta inactivo.");
        }
        if (dto.getRegistros().isEmpty()) {
            throw new IllegalArgumentException("Agrega al menos un registro de la rubrica.");
        }

        List<RegistroSubCriterio> registros = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        Set<Integer> vistos = new HashSet<>();

        for (RegistroSubCriterioDTO regDTO : dto.getRegistros()) {
            if (regDTO.getSubCriterioId() == null) {
                throw new IllegalArgumentException("Cada registro debe indicar su sub-criterio.");
            }
            if (!vistos.add(regDTO.getSubCriterioId())) {
                throw new IllegalArgumentException("El sub-criterio " + regDTO.getSubCriterioId()
                        + " viene repetido: se sumaria dos veces.");
            }
            SubCriterioRubrica subCriterio = subCriterioRepo.findById(regDTO.getSubCriterioId())
                    .orElseThrow(() -> new RuntimeException(
                            "Sub-criterio no encontrado con ID: " + regDTO.getSubCriterioId()));
            validarRegistro(regDTO, subCriterio, nivel);

            CalculadoraSubCriterio calculadora = calculadoras.get(subCriterio.getTipoCalculo());
            if (calculadora == null) {
                throw new RuntimeException("No hay calculadora registrada para el tipo '"
                        + subCriterio.getTipoCalculo() + "' del sub-criterio '"
                        + subCriterio.getNombre() + "'.");
            }

            RegistroSubCriterio registro = calculadora.calcular(
                    regDTO, subCriterio, nivel, dto.getCantidadAtletas());

            if (registro.getDeduccionesDriver() != null) {
                registro.getDeduccionesDriver().forEach(d -> d.setRegistroSubCriterio(registro));
            }
            if (registro.getRegistrosDriver() != null) {
                registro.getRegistrosDriver().forEach(d -> d.setRegistroSubCriterio(registro));
            }

            registros.add(registro);
            if (registro.getPuntajeFinal() != null) {
                total = total.add(registro.getPuntajeFinal());
            }
        }

        ResultadoCalculo resultado = new ResultadoCalculo();
        resultado.grupo = grupo;
        resultado.nivel = nivel;
        resultado.registros = registros;
        resultado.total = total.setScale(2, RoundingMode.HALF_UP);
        resultado.cierre = CierreRutina.calcular(resultado.total, nivel, dto.getDeducciones());
        return resultado;
    }

    // Coherencia del registro con la rubrica configurada: el sub-criterio debe aplicar al nivel y los drivers,
    // escalones y deducciones deben existir (antes se guardaba cualquier id y se ignoraba en silencio).
    private void validarRegistro(RegistroSubCriterioDTO reg, SubCriterioRubrica sub, NivelCompetencia nivel) {
        if (topeSeccionRepo.findByNivelIdAndSubCriterioIdOrderByOrdenDesc(nivel.getId(), sub.getId()).isEmpty()) {
            throw new IllegalArgumentException("El sub-criterio '" + sub.getNombre()
                    + "' no aplica al nivel " + nivel.getNombre() + ".");
        }
        if (reg.getDeducciones() != null) {
            Set<String> nombres = new HashSet<>();
            for (DeduccionDriverDTO d : reg.getDeducciones()) {
                if (d.getNombreDriver() == null || d.getNombreDriver().isBlank()) {
                    throw new IllegalArgumentException("Cada deduccion de '" + sub.getNombre() + "' debe indicar su driver.");
                }
                if (d.getNivelDeduccion() == null || d.getNivelDeduccion() < 0 || d.getNivelDeduccion() > 3) {
                    throw new IllegalArgumentException("El nivel de deduccion de '" + d.getNombreDriver()
                            + "' debe ser 0, 1, 2 o 3.");
                }
                if (!nombres.add(d.getNombreDriver().trim().toLowerCase())) {
                    throw new IllegalArgumentException("El driver '" + d.getNombreDriver()
                            + "' viene repetido en '" + sub.getNombre() + "'.");
                }
            }
        }
        if (reg.getDriversConstruccion() != null && !reg.getDriversConstruccion().isEmpty()) {
            List<DriverSubCriterio> drivers = driverRepo.findBySubCriterioId(sub.getId());
            for (DriverConstruccionDTO dc : reg.getDriversConstruccion()) {
                DriverSubCriterio driver = drivers.stream()
                        .filter(x -> x.getId().equals(dc.getDriverId())).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("El driver " + dc.getDriverId()
                                + " no pertenece a '" + sub.getNombre() + "'."));
                if (dc.getEscalonSeleccionadoId() != null) {
                    List<EscalonDriverNivel> escalones = escalonRepo
                            .findByDriverIdAndNivelIdOrderByOrden(driver.getId(), nivel.getId());
                    // Gimnasia usa los valores del tope y puede no tener escalones: solo se valida si existen.
                    if (!escalones.isEmpty() && escalones.stream()
                            .noneMatch(e -> e.getId().equals(dc.getEscalonSeleccionadoId()))) {
                        throw new IllegalArgumentException("El escalon " + dc.getEscalonSeleccionadoId()
                                + " no es valido para el driver '" + driver.getNombre() + "' en el nivel " + nivel.getNombre() + ".");
                    }
                }
            }
        }
    }

    // @Transactional: guarda EvaluacionRutina + todos los RegistroSubCriterio +
    // sus deduccionesDriver y registrosDriver como una sola unidad. Si cualquier
    // cálculo falla, no queda una evaluación a medio guardar.
    @Transactional
    public EvaluacionRutinaResponseDTO registrar(EvaluacionRutinaDTO dto) {
        ResultadoCalculo resultado = calcular(dto);

        // Doble clic o reenvio: misma rutina (grupo, nivel, fecha y evento) ya registrada.
        if (evaluacionRutinaRepo.existsByGrupoIdAndNivelIdAndFechaAndEventoIgnoreCase(
                dto.getGrupoId(), dto.getNivelId(), dto.getFecha(), dto.getEvento())) {
            throw new IllegalArgumentException("Esa rutina ya esta registrada para el grupo, nivel, fecha y evento indicados.");
        }

        EvaluacionRutina evaluacion = new EvaluacionRutina();
        evaluacion.setGrupo(resultado.grupo);
        evaluacion.setNivel(resultado.nivel);
        evaluacion.setFecha(dto.getFecha());
        evaluacion.setEvento(dto.getEvento());
        evaluacion.setCantidadAtletas(dto.getCantidadAtletas());
        evaluacion.setObservaciones(dto.getObservaciones());
        evaluacion.setPuntajeTotal(resultado.total);
        CierreRutina.Cierre c = resultado.cierre;
        evaluacion.setPuntajeMaximo(c.puntajeMaximo());
        evaluacion.setPorcentaje(c.porcentaje());
        evaluacion.setDeduccionesTotal(c.deduccionesTotal());
        evaluacion.setPuntajeFinal(c.puntajeFinal());
        evaluacion.setBanda(c.banda());
        c.deducciones().forEach(d -> d.setEvaluacionRutina(evaluacion));
        evaluacion.setDeducciones(new ArrayList<>(c.deducciones()));

        // Guardar cabecera primero para obtener el ID necesario para asociar
        // los RegistroSubCriterio.
        EvaluacionRutina guardada = evaluacionRutinaRepo.save(evaluacion);

        for (RegistroSubCriterio registro : resultado.registros) {
            registro.setEvaluacionRutina(guardada);
            registroSubCriterioRepo.save(registro);
        }

        return toResponseDTO(guardada, resultado.registros);
    }

    private void aplicarCierre(EvaluacionRutinaResponseDTO dto, BigDecimal maximo, BigDecimal porcentaje,
            BigDecimal deduccionesTotal, BigDecimal puntajeFinal, String banda, List<EvaluacionRutinaDeduccion> deducciones) {
        dto.setPuntajeMaximo(maximo);
        dto.setPorcentaje(porcentaje);
        dto.setDeduccionesTotal(deduccionesTotal);
        dto.setPuntajeFinal(puntajeFinal);
        dto.setBanda(banda);
        dto.setDeducciones((deducciones == null ? List.<EvaluacionRutinaDeduccion>of() : deducciones).stream().map(d -> {
            DeduccionResultadoDTO r = new DeduccionResultadoDTO();
            r.setTipo(d.getTipo());
            r.setDescripcion(d.getDescripcion());
            r.setCantidad(d.getCantidad());
            r.setPuntosUnitarios(d.getPuntosUnitarios());
            r.setTotal(d.getTotal());
            return r;
        }).collect(Collectors.toList()));
    }

    // Corre exactamente el mismo cálculo que registrar(), pero no persiste
    // nada — pensado para que la pantalla de "revisar antes de guardar"
    // muestre el desglose real (incluyendo detalleCalculo) contra la hoja de
    // papel que se está digitando, y el usuario decida si guarda o corrige.
    public EvaluacionRutinaResponseDTO previsualizar(EvaluacionRutinaDTO dto) {
        ResultadoCalculo resultado = calcular(dto);

        EvaluacionRutinaResponseDTO responseDto = new EvaluacionRutinaResponseDTO();
        responseDto.setId(null);
        responseDto.setGrupoId(resultado.grupo.getId());
        responseDto.setNombreGrupo(resultado.grupo.getNombre());
        responseDto.setNivelId(resultado.nivel.getId());
        responseDto.setNivel(resultado.nivel.getNombre());
        responseDto.setFecha(dto.getFecha());
        responseDto.setEvento(dto.getEvento());
        responseDto.setCantidadAtletas(dto.getCantidadAtletas());
        responseDto.setPuntajeTotal(resultado.total);
        responseDto.setObservaciones(dto.getObservaciones());
        responseDto.setRegistros(mapearRegistros(resultado.registros));
        CierreRutina.Cierre c = resultado.cierre;
        aplicarCierre(responseDto, c.puntajeMaximo(), c.porcentaje(), c.deduccionesTotal(), c.puntajeFinal(), c.banda(), c.deducciones());
        return responseDto;
    }

    public List<EvaluacionRutinaResponseDTO> listarPorGrupo(Integer grupoId) {
        if (!grupoEntrenamientoRepo.existsById(grupoId)) {
            throw new RuntimeException("Grupo de entrenamiento no encontrado con ID: " + grupoId);
        }
        return evaluacionRutinaRepo.findByGrupoIdOrderByFechaDesc(grupoId).stream()
                .map(e -> toResponseDTO(e, e.getRegistros()))
                .collect(Collectors.toList());
    }

    public EvaluacionRutinaResponseDTO obtenerPorId(Integer id) {
        EvaluacionRutina e = evaluacionRutinaRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Evaluación de rutina no encontrada con ID: " + id));
        return toResponseDTO(e, e.getRegistros());
    }

    public void eliminar(Integer id) {
        if (!evaluacionRutinaRepo.existsById(id)) {
            throw new RuntimeException("Evaluación de rutina no encontrada con ID: " + id);
        }
        evaluacionRutinaRepo.deleteById(id);
    }

    private EvaluacionRutinaResponseDTO toResponseDTO(EvaluacionRutina e, List<RegistroSubCriterio> registros) {
        EvaluacionRutinaResponseDTO dto = new EvaluacionRutinaResponseDTO();
        dto.setId(e.getId());
        dto.setGrupoId(e.getGrupo().getId());
        dto.setNombreGrupo(e.getGrupo().getNombre());
        dto.setNivelId(e.getNivel().getId());
        dto.setNivel(e.getNivel().getNombre());
        dto.setFecha(e.getFecha());
        dto.setEvento(e.getEvento());
        dto.setCantidadAtletas(e.getCantidadAtletas());
        dto.setPuntajeTotal(e.getPuntajeTotal());
        dto.setObservaciones(e.getObservaciones());
        dto.setRegistros(mapearRegistros(registros));
        aplicarCierre(dto, e.getPuntajeMaximo(), e.getPorcentaje(), e.getDeduccionesTotal(), e.getPuntajeFinal(), e.getBanda(), e.getDeducciones());
        return dto;
    }

    // NOTA sobre detalleCalculo: solo viene lleno cuando `registros` son
    // objetos recién calculados en memoria (registrar() o previsualizar()),
    // porque es un campo @Transient — no sobrevive un findById() después de
    // que Hibernate descarta la instancia original. Para una evaluación ya
    // guardada (listarPorGrupo/obtenerPorId) este campo llega null; el
    // detalle solo tiene sentido en el momento de calcular/revisar, no como
    // historial permanente.
    private List<RegistroSubCriterioResponseDTO> mapearRegistros(List<RegistroSubCriterio> registros) {
        if (registros == null) {
            return List.of();
        }
        return registros.stream().map(r -> {
            RegistroSubCriterioResponseDTO rd = new RegistroSubCriterioResponseDTO();
            rd.setId(r.getId());
            rd.setSubCriterioId(r.getSubCriterio().getId());
            rd.setNombreSubCriterio(r.getSubCriterio().getNombre());
            rd.setSeccion(r.getSubCriterio().getSeccion());
            rd.setPuntajeBase(r.getPuntajeBase());
            rd.setPuntajeDrivers(r.getPuntajeDrivers());
            rd.setPuntajeFinal(r.getPuntajeFinal());
            rd.setDetalleCalculo(r.getDetalleCalculo());
            return rd;
        }).collect(Collectors.toList());
    }
}