package com.varcal.cheermanager.Service.Org_dep;

import java.sql.Date;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.DTO.Org_dep.CandidatoGrupoDTO;
import com.varcal.cheermanager.DTO.Org_dep.CandidatosGrupoResponseDTO;
import com.varcal.cheermanager.DTO.Org_dep.DeportistaInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.GrupoElegibleDTO;
import com.varcal.cheermanager.DTO.Org_dep.GrupoEntrenamientoResponseDTO;
import com.varcal.cheermanager.DTO.Org_dep.GruposElegiblesResponseDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorResponseDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorUpdateDTO;
import com.varcal.cheermanager.DTO.Persona.HorarioEntrenadorResponseDTO;
import com.varcal.cheermanager.Models.Horario_Asistencia.HorarioEntrenamiento;
import com.varcal.cheermanager.repository.Horario_Asistencia.HorarioEntrenamientoRepository;
import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenador;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Service.Org_dep.PlanGruposReglas.Franja;
import com.varcal.cheermanager.Service.Org_dep.PlanGruposReglas.GrupoConFranjas;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenadorRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.DTO.Org_dep.GrupoEntrenamientoResponseDTO;

@Service
public class GrupoEntrenamientoService {

    @Autowired
    private GrupoEntrenamientoRepository grupoEntrenamientoRepository;

    @Autowired
    private DeportistaPerteneceGrupoRepository deportistaPerteneceGrupoRepository;

    @Autowired
    private InscripcionConsultaService inscripcionConsulta;

    @Autowired
    private DeportistaRepository deportistaRepository;

    @Autowired
    private GrupoEntrenadorRepository grupoEntrenadorRepository;

    @Autowired
    private HorarioEntrenamientoRepository horarioEntrenamientoRepository;

    @Autowired
    private com.varcal.cheermanager.repository.Org_dep.InscripcionRepository inscripcionRepository;

    @Autowired
    private EntrenadorRepository entrenadorRepository;

    @Transactional
    public GrupoEntrenamientoResponseDTO crearGrupoEntrenamiento(
            GrupoEntrenamiento grupo) throws Exception {

        try {
            GrupoEntrenamiento guardado = grupoEntrenamientoRepository.save(grupo);

            return convertirAGrupoResponseDTO(guardado);

        } catch (Exception e) {
            throw new Exception(
                    "Error al crear el grupo de entrenamiento.", e);
        }
    }

    public void GrupoService(GrupoEntrenamientoRepository grupoRepository) {
        this.grupoEntrenamientoRepository = grupoRepository;
    }

    // Se mantiene por compatibilidad (llama al mismo SP de siempre), pero el
    // front ya no lo usa para pintar la lista de candidatos: ver
    // obtenerCandidatosGrupo, que resuelve todo en una sola llamada y con
    // motivo estructurado en vez de un string suelto.
    public String verificarElegibilidadDeportista(Integer grupoId, Integer deportistaId) {
        // Antes llamaba a una funcion de MySQL
        // (verificar_elegibilidad_deportista_grupo) que no estaba en los
        // scripts del proyecto: una base nueva fallaba con "FUNCTION does not exist".
        // Ahora se calcula aqui,
        // con las mismas reglas que /candidatos (cupo y rango de ano de nacimiento de
        // la categoria).
        GrupoEntrenamiento grupo = grupoEntrenamientoRepository.findById(grupoId)
                .orElseThrow(() -> new RuntimeException("Grupo no encontrado"));
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado"));

        String motivoPlan = motivoPlanYHorarios(cargarContextoHorarios(), deportistaId, grupoId);
        if (motivoPlan != null) {
            return motivoPlan;
        }
        CategoriaNivel categoria = grupo.getCategoriaNivel();
        Integer cupoMaximo = categoria != null ? categoria.getCantidadMax() : null;
        int cupoActual = deportistaPerteneceGrupoRepository.findByGrupoIdAndFechaFinIsNull(grupoId).size();
        boolean lleno = cupoMaximo != null && cupoActual >= cupoMaximo;
        java.time.LocalDate nac = deportista.getPersona().getFechaNacimiento();
        String motivo = calcularMotivoNoElegible(nac != null ? nac.getYear() : null,
                categoria != null ? categoria.getAñoNacimientoMin() : null,
                categoria != null ? categoria.getAñoNacimientoMax() : null, lleno, cupoActual, cupoMaximo);
        return motivo == null ? "Elegible" : motivo;
    }

    public String agregarDeportistaAGrupo(Integer deportistaId, Integer grupoId, String observaciones) {
        return agregarDeportistaAGrupo(deportistaId, grupoId, observaciones, null);
    }

    /** fechaInicio: desde cuando esta en el grupo (hoy si no se indica; no puede ser futura). Fija el centro de costo de sus facturas de esa epoca. */
    public String agregarDeportistaAGrupo(Integer deportistaId, Integer grupoId, String observaciones, java.time.LocalDate fechaInicio) {
        java.time.LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        if (fechaInicio != null && fechaInicio.isAfter(hoy)) {
            throw new RuntimeException("La fecha de inicio en el grupo no puede ser futura");
        }
        if (deportistaPerteneceGrupoRepository.existsByDeportistaIdAndGrupoIdAndFechaFinIsNull(deportistaId, grupoId)) {
            throw new RuntimeException("El deportista ya pertenece a este grupo");
        }

        GrupoEntrenamiento grupo = grupoEntrenamientoRepository.findById(grupoId)
                .orElseThrow(() -> new RuntimeException("Grupo no encontrado"));
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado"));

        // Puede estar en varios grupos si su plan permite las sesiones y los horarios no se cruzan.
        String motivoPlan = motivoPlanYHorarios(cargarContextoHorarios(), deportistaId, grupoId);
        if (motivoPlan != null) {
            throw new RuntimeException(motivoPlan);
        }

        // Cupo y rango de ano de la categoria son un AVISO, no un bloqueo: el entrenador o el director decide
        // si el deportista se queda (de forma temporal o permanente). Se calcula antes de guardar.
        CategoriaNivel categoria = grupo.getCategoriaNivel();
        Integer cupoMaximo = categoria != null ? categoria.getCantidadMax() : null;
        int cupoActual = deportistaPerteneceGrupoRepository.findByGrupoIdAndFechaFinIsNull(grupoId).size();
        java.time.LocalDate nac = deportista.getPersona() != null ? deportista.getPersona().getFechaNacimiento() : null;
        String aviso = calcularMotivoNoElegible(nac != null ? nac.getYear() : null,
                categoria != null ? categoria.getAñoNacimientoMin() : null,
                categoria != null ? categoria.getAñoNacimientoMax() : null,
                cupoMaximo != null && cupoActual >= cupoMaximo, cupoActual, cupoMaximo);

        DeportistaPerteneceGrupo membresia = new DeportistaPerteneceGrupo();
        membresia.setGrupo(grupo);
        membresia.setDeportista(deportista);
        membresia.setFechaInicio(fechaInicio != null ? fechaInicio : hoy);
        // fechaFin queda null → membresía activa
        deportistaPerteneceGrupoRepository.save(membresia);

        return aviso == null
                ? "Deportista agregado correctamente al grupo"
                : "Deportista agregado al grupo. Aviso: " + aviso;
    }

    @Transactional
    public String asignarEntrenadorAGrupo(AsignacionEntrenadorDTO dto) {
        try {
            if (grupoEntrenadorRepository.existsByEntrenadorIdAndGrupoIdAndFechaFinIsNull(
                    dto.getEntrenadorId(), dto.getGrupoId())) {
                throw new RuntimeException("El entrenador ya está asignado activamente a este grupo");
            }

            GrupoEntrenamiento grupo = grupoEntrenamientoRepository.findById(dto.getGrupoId())
                    .orElseThrow(() -> new RuntimeException("Grupo no encontrado"));
            Entrenador entrenador = entrenadorRepository.findById(dto.getEntrenadorId())
                    .orElseThrow(() -> new RuntimeException("Entrenador no encontrado"));

            GrupoEntrenador asignacion = new GrupoEntrenador();
            asignacion.setGrupo(grupo);
            asignacion.setEntrenador(entrenador);
            asignacion.setFechaInicio(LocalDate.parse(dto.getFechaInicio()));
            asignacion.setFechaFin(
                    dto.getFechaFin() != null && !dto.getFechaFin().isEmpty()
                            ? LocalDate.parse(dto.getFechaFin())
                            : null);
            asignacion.setRol(dto.getRol());

            grupoEntrenadorRepository.save(asignacion);

            return "Entrenador asignado correctamente al grupo";
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            return "Error al asignar entrenador: " + ErrorPublico.de(e);
        }
    }

    // ===== Candidatos de un grupo, en una sola llamada =====
    //
    // Antes el front pedía la lista completa de inscritos y, por cada uno,
    // un GET individual a /verificar-elegibilidad (N+1: con 60 inscritos,
    // 60 requests solo para abrir el modal). Acá se resuelve todo junto:
    //
    // 1. Se parte de deportistas con inscripción "Activa" y SIN grupo
    // asignado actualmente (ya descarta de entrada a quien no puede ser
    // candidato, en vez de preguntarle al SP uno por uno).
    // 2. Se calcula el cupo actual del grupo contando membresías activas en
    // grupo_deportista (fechaFin null).
    // 3. Se valida el rango de año de nacimiento de la categoría del grupo
    // (año_nacimiento_min/max) y el cupo máximo (cantidad_max), ambos ya
    // existentes en categorias_nivel pero sin usar en ningún lado del
    // código hasta ahora.
    //
    // El resultado ya viene separado en elegibles/no-elegibles y con motivo
    // legible, para que el front no tenga que interpretar texto libre.
    public CandidatosGrupoResponseDTO obtenerCandidatosGrupo(Integer grupoId) {
        GrupoEntrenamiento grupo = grupoEntrenamientoRepository.findById(grupoId)
                .orElseThrow(() -> new RuntimeException("Grupo no encontrado"));

        CategoriaNivel categoria = grupo.getCategoriaNivel();
        Integer añoMin = categoria != null ? categoria.getAñoNacimientoMin() : null;
        Integer añoMax = categoria != null ? categoria.getAñoNacimientoMax() : null;
        Integer cupoMaximo = categoria != null ? categoria.getCantidadMax() : null;

        int cupoActual = deportistaPerteneceGrupoRepository.findByGrupoIdAndFechaFinIsNull(grupoId).size();
        boolean grupoLleno = cupoMaximo != null && cupoActual >= cupoMaximo;

        List<CandidatoGrupoDTO> elegibles = new ArrayList<>();
        List<CandidatoGrupoDTO> noElegibles = new ArrayList<>();

        // Un deportista puede estar en varios grupos: se descarta solo a quien ya esta en ESTE grupo.
        java.util.Set<Integer> yaEnEsteGrupo = deportistaPerteneceGrupoRepository.findByGrupoIdAndFechaFinIsNull(grupoId)
                .stream().map(m -> m.getDeportista().getId()).collect(Collectors.toSet());
        ContextoHorarios contexto = cargarContextoHorarios();

        List<DeportistaInscritoDTO> candidatos = inscripcionConsulta.obtenerDeportistasInscritosDTO().stream()
                .filter(d -> "Activa".equalsIgnoreCase(d.getEstadoInscripcion()))
                .filter(d -> !yaEnEsteGrupo.contains(d.getDeportistaId()))
                .toList();

        for (DeportistaInscritoDTO d : candidatos) {
            Integer añoNacimiento = d.getFechaNacimiento() != null ? d.getFechaNacimiento().getYear() : null;
            Integer edad = d.getFechaNacimiento() != null
                    ? Period.between(d.getFechaNacimiento(), com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()).getYears()
                    : null;

            String motivoCategoria = calcularMotivoNoElegible(añoNacimiento, añoMin, añoMax, grupoLleno, cupoActual,
                    cupoMaximo);
            String motivoPlan = motivoPlanYHorarios(contexto, d.getDeportistaId(), grupoId);
            String motivo = motivoCategoria != null ? motivoCategoria : motivoPlan;
            // Cupo y rango de ano son avisos (decide el entrenador/director); cruce de horario y sesiones del plan bloquean.
            boolean permiteExcepcion = motivoCategoria != null && motivoPlan == null;

            CandidatoGrupoDTO dto = new CandidatoGrupoDTO(
                    d.getDeportistaId(),
                    d.getNombre() + " " + d.getApellidos(),
                    d.getGenero(),
                    d.getNivel(),
                    d.getFechaNacimiento(),
                    edad,
                    motivo == null,
                    motivo,
                    permiteExcepcion);

            if (motivo == null) {
                elegibles.add(dto);
            } else {
                noElegibles.add(dto);
            }
        }

        elegibles.sort(Comparator.comparing(CandidatoGrupoDTO::getNombreCompleto));
        noElegibles.sort(Comparator.comparing(CandidatoGrupoDTO::getNombreCompleto));

        return new CandidatosGrupoResponseDTO(grupo.getNombre(), cupoActual, cupoMaximo, elegibles, noElegibles);
    }

    // Agregar en GrupoEntrenamientoService.java (junto a obtenerCandidatosGrupo)

    // ===== Grupos elegibles para un deportista, en una sola llamada =====
    //
    // Reverso de obtenerCandidatosGrupo: en vez de "¿quién entra en este
    // grupo?", resuelve "¿en qué grupos entra este deportista?". Reusa la
    // misma regla (año de nacimiento de la categoría + cupo del grupo) para
    // que las dos vistas nunca queden desincronizadas si el criterio cambia.
    @Transactional(readOnly = true)
    public GruposElegiblesResponseDTO obtenerGruposElegiblesParaDeportista(Integer deportistaId) {
        DeportistaInscritoDTO deportista = inscripcionConsulta.obtenerDeportistasInscritosDTO().stream()
                .filter(d -> d.getDeportistaId().equals(deportistaId))
                .findFirst()
                .orElseThrow(() -> new RuntimeException(
                        "El deportista no tiene una inscripción activa"));

        Integer añoNacimiento = deportista.getFechaNacimiento() != null
                ? deportista.getFechaNacimiento().getYear()
                : null;

        List<GrupoElegibleDTO> elegibles = new ArrayList<>();
        List<GrupoElegibleDTO> noElegibles = new ArrayList<>();

        // Sesiones por semana del plan de mensualidad con que se matriculo (inscripcion activa).
        ContextoHorarios contexto = cargarContextoHorarios();
        Integer sesionesPlan = contexto.sesionesPlan.get(deportistaId);

        for (GrupoEntrenamiento grupo : grupoEntrenamientoRepository.findAll()) {
            CategoriaNivel categoria = grupo.getCategoriaNivel();
            Integer añoMin = categoria != null ? categoria.getAñoNacimientoMin() : null;
            Integer añoMax = categoria != null ? categoria.getAñoNacimientoMax() : null;
            Integer cupoMaximo = categoria != null ? categoria.getCantidadMax() : null;

            int cupoActual = deportistaPerteneceGrupoRepository
                    .findByGrupoIdAndFechaFinIsNull(grupo.getId()).size();
            boolean grupoLleno = cupoMaximo != null && cupoActual >= cupoMaximo;

            String motivo = calcularMotivoNoElegible(añoNacimiento, añoMin, añoMax, grupoLleno,
                    cupoActual, cupoMaximo);

            int sesionesGrupo = sesionesSemanalesDelGrupo(grupo.getId());
            if (motivo == null) {
                motivo = motivoPlanYHorarios(contexto, deportistaId, grupo.getId());
            }

            GrupoElegibleDTO dto = new GrupoElegibleDTO(
                    grupo.getId(),
                    grupo.getNombre(),
                    grupo.getTipoGrupo() != null ? grupo.getTipoGrupo().getNombre() : null,
                    categoria != null ? categoria.getNombre() : null,
                    cupoActual,
                    cupoMaximo,
                    motivo == null,
                    motivo,
                    sesionesGrupo,
                    sesionesPlan);

            if (motivo == null) {
                elegibles.add(dto);
            } else {
                noElegibles.add(dto);
            }
        }

        elegibles.sort(Comparator.comparing(GrupoElegibleDTO::getNombreGrupo));
        noElegibles.sort(Comparator.comparing(GrupoElegibleDTO::getNombreGrupo));

        return new GruposElegiblesResponseDTO(
                deportista.getDeportistaId(),
                deportista.getNombre() + " " + deportista.getApellidos(),
                elegibles,
                noElegibles);
    }

    // ===== Varios grupos por deportista: plan y cruces de horario =====

    /** Datos que se leen una sola vez por llamada para no consultar la base por cada deportista. */
    private static final class ContextoHorarios {
        final java.util.Map<Integer, GrupoConFranjas> grupos = new java.util.HashMap<>();
        final java.util.Map<Integer, List<Integer>> gruposDelDeportista = new java.util.HashMap<>();
        final java.util.Map<Integer, Integer> sesionesPlan = new java.util.HashMap<>();
    }

    private ContextoHorarios cargarContextoHorarios() {
        ContextoHorarios c = new ContextoHorarios();

        java.util.Map<Integer, List<Franja>> franjas = new java.util.HashMap<>();
        for (HorarioEntrenamiento he : horarioEntrenamientoRepository.findAll()) {
            if (he.getHorario() == null || he.getHorario().getDia() == null || he.getGrupoEntrenamiento() == null) {
                continue;
            }
            franjas.computeIfAbsent(he.getGrupoEntrenamiento().getId(), k -> new ArrayList<>())
                    .add(new Franja(he.getHorario().getDia().getId(), he.getHorario().getDia().getDia(),
                            he.getHorario().getHoraInicio(), he.getHorario().getHoraFin()));
        }
        for (Object[] fila : deportistaPerteneceGrupoRepository.gruposVigentesPorDeportista()) {
            Integer deportistaId = (Integer) fila[0];
            String nombre = (String) fila[1];
            Integer grupoId = (Integer) fila[2];
            c.gruposDelDeportista.computeIfAbsent(deportistaId, k -> new ArrayList<>()).add(grupoId);
            c.grupos.putIfAbsent(grupoId, new GrupoConFranjas(grupoId, nombre, franjas.getOrDefault(grupoId, List.of())));
        }
        // El grupo que se quiere agregar puede no tener a nadie todavia: se completa al evaluarlo.
        for (GrupoEntrenamiento g : grupoEntrenamientoRepository.findAll()) {
            c.grupos.putIfAbsent(g.getId(), new GrupoConFranjas(g.getId(), g.getNombre(), franjas.getOrDefault(g.getId(), List.of())));
        }
        for (com.varcal.cheermanager.Models.Org_dep.Inscripcion i : inscripcionRepository
                .findByEstadoAndPlanMensualidadIsNotNull(com.varcal.cheermanager.Models.Org_dep.Inscripcion.EstadoInscripcion.Activa)) {
            if (i.getPlanMensualidad().getSesionesSemanales() != null && i.getDeportista() != null) {
                c.sesionesPlan.putIfAbsent(i.getDeportista().getId(), i.getPlanMensualidad().getSesionesSemanales());
            }
        }
        return c;
    }

    /** Motivo por el que el deportista no puede sumar este grupo (plan o cruce de horario), o null si puede. */
    private String motivoPlanYHorarios(ContextoHorarios c, Integer deportistaId, Integer grupoId) {
        GrupoConFranjas nuevo = c.grupos.get(grupoId);
        if (nuevo == null) {
            return null;
        }
        List<GrupoConFranjas> actuales = c.gruposDelDeportista.getOrDefault(deportistaId, List.of()).stream()
                .map(c.grupos::get).filter(java.util.Objects::nonNull).toList();
        return PlanGruposReglas.motivoNoPuedeEntrar(c.sesionesPlan.get(deportistaId), actuales, nuevo);
    }

    /** Dias distintos de la semana en que entrena el grupo, segun sus horarios. */
    private int sesionesSemanalesDelGrupo(Integer grupoId) {
        return (int) horarioEntrenamientoRepository.findByGrupoEntrenamientoId(grupoId).stream()
                .filter(h -> h.getHorario() != null && h.getHorario().getDia() != null)
                .map(h -> h.getHorario().getDia()).distinct().count();
    }

    private String calcularMotivoNoElegible(Integer añoNacimiento, Integer añoMin, Integer añoMax,
            boolean grupoLleno, int cupoActual, Integer cupoMaximo) {
        if (grupoLleno) {
            return "Cupo lleno (" + cupoActual + "/" + cupoMaximo + ")";
        }
        if (añoNacimiento != null && añoMin != null && añoNacimiento < añoMin) {
            return "Nacido en " + añoNacimiento + ": fuera del rango de esta categoría (desde " + añoMin + ")";
        }
        if (añoNacimiento != null && añoMax != null && añoNacimiento > añoMax) {
            return "Nacido en " + añoNacimiento + ": fuera del rango de esta categoría (hasta " + añoMax + ")";
        }
        return null;
    }

    /**
     * Corrige desde cuando esta un deportista en el grupo (membresia vigente). Solo afecta a las facturas que se emitan
     * desde ahora: las ya emitidas conservan su centro de costo (foto fija).
     */
    @Transactional
    public String corregirFechaInicio(Integer grupoId, Integer deportistaId, java.time.LocalDate fechaInicio) {
        if (fechaInicio == null) throw new RuntimeException("Indica la fecha de inicio");
        if (fechaInicio.isAfter(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy())) {
            throw new RuntimeException("La fecha de inicio en el grupo no puede ser futura");
        }
        DeportistaPerteneceGrupo membresia = deportistaPerteneceGrupoRepository
                .findByGrupoIdAndDeportistaIdAndFechaFinIsNull(grupoId, deportistaId)
                .orElseThrow(() -> new RuntimeException("El deportista no pertenece actualmente a este grupo"));
        membresia.setFechaInicio(fechaInicio);
        deportistaPerteneceGrupoRepository.save(membresia);
        return "Fecha de inicio actualizada";
    }

    // ===== Quitar deportista de un grupo =====
    //
    // Cierra la membresía (fechaFin = hoy) en vez de borrar la fila, para
    // conservar el historial de a qué grupos perteneció el deportista y
    // cuándo (historialGrupos en Deportista ya depende de esto). Al cerrarla,
    // el deportista vuelve a aparecer como candidato disponible para
    // cualquier grupo (incluido el mismo) en obtenerCandidatosGrupo.
    @Transactional
    public String quitarDeportistaDeGrupo(Integer grupoId, Integer deportistaId) {
        DeportistaPerteneceGrupo membresia = deportistaPerteneceGrupoRepository
                .findByGrupoIdAndDeportistaIdAndFechaFinIsNull(grupoId, deportistaId)
                .orElseThrow(() -> new RuntimeException("El deportista no pertenece actualmente a este grupo"));

        membresia.setFechaFin(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        deportistaPerteneceGrupoRepository.save(membresia);

        return "Deportista removido del grupo correctamente";
    }

    // ===== Historial de asignaciones entrenador-grupo (panel en
    // entrenadores/page.tsx) =====

    public List<AsignacionEntrenadorResponseDTO> listarAsignacionesPorEntrenador(Integer entrenadorId) {
        return grupoEntrenadorRepository.findByEntrenadorIdOrderByFechaInicioDesc(entrenadorId).stream()
                .map(this::toAsignacionResponseDTO)
                .collect(Collectors.toList());
    }

    // Edita rol y/o fechaFin de una asignación existente. No se permite
    // reasignar el entrenador o el grupo desde acá — si el entrenador
    // cambió de grupo, es una asignación nueva, no una edición de esta.
    public AsignacionEntrenadorResponseDTO actualizarAsignacionEntrenador(Integer asignacionId,
            AsignacionEntrenadorUpdateDTO dto) {
        GrupoEntrenador asignacion = grupoEntrenadorRepository.findById(asignacionId)
                .orElseThrow(() -> new RuntimeException("Asignación no encontrada"));

        if (dto.getRol() != null && !dto.getRol().isBlank()) {
            asignacion.setRol(dto.getRol());
        }
        // fechaFin explícita en null limpia el campo (permite "reabrir" una
        // asignación que se había cerrado por error); string vacío se trata
        // igual que null por si el frontend manda "" en vez de omitir el campo.
        asignacion.setFechaFin(
                dto.getFechaFin() != null && !dto.getFechaFin().isBlank()
                        ? LocalDate.parse(dto.getFechaFin())
                        : null);

        return toAsignacionResponseDTO(grupoEntrenadorRepository.save(asignacion));
    }

    // Mismo criterio que quitarDeportistaDeGrupo: no se borra el registro,
    // se cierra con fechaFin = hoy. Conserva el historial de quién entrenó
    // a quién y cuándo.
    public String finalizarAsignacionEntrenador(Integer asignacionId) {
        GrupoEntrenador asignacion = grupoEntrenadorRepository.findById(asignacionId)
                .orElseThrow(() -> new RuntimeException("Asignación no encontrada"));

        if (asignacion.getFechaFin() != null) {
            throw new RuntimeException("Esta asignación ya estaba finalizada");
        }

        asignacion.setFechaFin(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        grupoEntrenadorRepository.save(asignacion);

        return "Asignación finalizada correctamente";
    }

    private AsignacionEntrenadorResponseDTO toAsignacionResponseDTO(GrupoEntrenador a) {
        AsignacionEntrenadorResponseDTO dto = new AsignacionEntrenadorResponseDTO();
        dto.setId(a.getId());
        dto.setGrupoId(a.getGrupo().getId());
        dto.setGrupoNombre(a.getGrupo().getNombre());
        dto.setRol(a.getRol());
        dto.setFechaInicio(a.getFechaInicio());
        dto.setFechaFin(a.getFechaFin());
        return dto;
    }

    // ===== Panel "Horarios" en entrenadores/page.tsx =====
    //
    // No es una entidad propia: es la unión de las asignaciones ACTIVAS de
    // este entrenador (GrupoEntrenador, fechaFin == null) con los bloques de
    // horario reales de cada uno de esos grupos (Horario, vía
    // HorarioEntrenamiento). Un mismo grupo puede tener varios bloques
    // (ej. lunes y miércoles), así que un entrenador con 1 grupo puede
    // aparecer con varias filas acá — todas comparten el mismo asignacionId.
    public List<HorarioEntrenadorResponseDTO> listarHorarioPorEntrenador(Integer entrenadorId) {
        List<HorarioEntrenadorResponseDTO> resultado = new ArrayList<>();

        List<GrupoEntrenador> activas = grupoEntrenadorRepository.findByEntrenadorIdOrderByFechaInicioDesc(entrenadorId)
                .stream()
                .filter(a -> a.getFechaFin() == null)
                .collect(Collectors.toList());

        for (GrupoEntrenador asignacion : activas) {
            List<HorarioEntrenamiento> bloques = horarioEntrenamientoRepository
                    .findByGrupoEntrenamientoId(asignacion.getGrupo().getId());

            for (HorarioEntrenamiento bloque : bloques) {
                HorarioEntrenadorResponseDTO dto = new HorarioEntrenadorResponseDTO();
                dto.setAsignacionId(asignacion.getId());
                dto.setGrupoId(asignacion.getGrupo().getId());
                dto.setGrupoNombre(asignacion.getGrupo().getNombre());
                dto.setRol(asignacion.getRol());
                dto.setDia(bloque.getHorario().getDia().getDia());
                dto.setHoraInicio(bloque.getHorario().getHoraInicio());
                dto.setHoraFin(bloque.getHorario().getHoraFin());
                resultado.add(dto);
            }
        }

        return resultado;
    }

    private GrupoEntrenamientoResponseDTO convertirAGrupoResponseDTO(
            GrupoEntrenamiento grupo) {

        GrupoEntrenamientoResponseDTO dto = new GrupoEntrenamientoResponseDTO();

        dto.setId(grupo.getId().longValue());
        dto.setNombre(grupo.getNombre());
        // dto.setDescripcion(grupo.getDescripcion());
        if (grupo.getCategoriaNivel() != null) {
            dto.setNivelId(
                    grupo.getCategoriaNivel().getId().longValue());

            dto.setNombreNivel(
                    grupo.getCategoriaNivel().getNombre());
        }

        // Completar con las relaciones reales de nivel y temporada.

        dto.setCantidadDeportistas(0);

        return dto;
    }
}