package com.varcal.cheermanager.Service.Org_dep;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorResponseDTO;
import com.varcal.cheermanager.DTO.Persona.AsignacionEntrenadorUpdateDTO;
import com.varcal.cheermanager.DTO.Persona.HorarioEntrenadorResponseDTO;
import com.varcal.cheermanager.Models.Horario_Asistencia.HorarioEntrenamiento;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenador;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.repository.Horario_Asistencia.HorarioEntrenamientoRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenadorRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;

/**
 * Asignaciones entrenador-grupo: alta, edicion, cierre, historial por entrenador y su panel de horarios.
 * (Antes vivian en GrupoEntrenamientoService, junto a las membresias y la elegibilidad de deportistas.)
 */
@Service
public class AsignacionEntrenadorService {

    @Autowired
    private GrupoEntrenadorRepository grupoEntrenadorRepository;

    @Autowired
    private GrupoEntrenamientoRepository grupoEntrenamientoRepository;

    @Autowired
    private EntrenadorRepository entrenadorRepository;

    @Autowired
    private HorarioEntrenamientoRepository horarioEntrenamientoRepository;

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
            if (entrenador.getEstado() != null && entrenador.getEstado().getEstado() != null
                    && ("Retirado".equalsIgnoreCase(entrenador.getEstado().getEstado())
                            || "Inactivo".equalsIgnoreCase(entrenador.getEstado().getEstado()))) {
                throw new RuntimeException("El entrenador esta " + entrenador.getEstado().getEstado().toLowerCase()
                        + ": no se le asignan grupos");
            }
            LocalDate inicio = LocalDate.parse(dto.getFechaInicio());
            LocalDate fin = dto.getFechaFin() != null && !dto.getFechaFin().isEmpty()
                    ? LocalDate.parse(dto.getFechaFin())
                    : null;
            if (fin != null && fin.isBefore(inicio)) {
                throw new RuntimeException("La fecha de fin no puede ser anterior a la de inicio");
            }
            asignacion.setFechaInicio(inicio);
            asignacion.setFechaFin(fin);
            asignacion.setRol(dto.getRol());

            grupoEntrenadorRepository.save(asignacion);

            return "Entrenador asignado correctamente al grupo";
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            return "Error al asignar entrenador: " + ErrorPublico.de(e);
        }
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
        // Editar nunca reabre: sin fechaFin (null o vacia) la fecha queda como estaba. Una asignacion cerrada
        // no vuelve a abrirse por aca (reaparecia en el horario y en la precarga de horas, y podia duplicar
        // la asignacion activa del grupo): si el entrenador vuelve, se crea una asignacion nueva.
        if (dto.getFechaFin() != null && !dto.getFechaFin().isBlank()) {
            LocalDate fin = LocalDate.parse(dto.getFechaFin());
            if (asignacion.getFechaInicio() != null && fin.isBefore(asignacion.getFechaInicio())) {
                throw new RuntimeException("La fecha de fin no puede ser anterior a la de inicio");
            }
            asignacion.setFechaFin(fin);
        }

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
}
