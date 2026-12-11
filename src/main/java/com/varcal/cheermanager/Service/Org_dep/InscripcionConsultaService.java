package com.varcal.cheermanager.Service.Org_dep;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.varcal.cheermanager.DTO.Org_dep.DeportistaInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.DeportistaNoInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionDetalleDto;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionSimpleDTO;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;

/**
 * Consultas de inscripciones y deportistas inscritos / no inscritos (solo lectura, sobre las vistas SQL).
 * (Antes vivian en InscripcionService, junto a la creacion, la actualizacion y el cobro mensual.)
 */
@Service
public class InscripcionConsultaService {

    @Autowired
    private InscripcionRepository inscripcionRepository;

    @Autowired
    private FacturaRepository facturaRepository;

        public List<Object[]> obtenerDetalleInscripciones() {
        return inscripcionRepository.obtenerVistaInscripcionesDetalle();
    }

        public List<InscripcionSimpleDTO> listarInscripcionesSimples() {
        return inscripcionRepository.findAll().stream().map(ins -> {
            InscripcionSimpleDTO dto = new InscripcionSimpleDTO();
            dto.setId(ins.getId().intValue());
            dto.setDeportista(ins.getDeportista().getPersona().getNombre() + " "
                    + ins.getDeportista().getPersona().getApellidos());
            dto.setFechaInscripcion(ins.getFechaInscripcion());
            dto.setPlanPago(ins.getPlanPago().getTipoPlan().getNombre());
            dto.setEstado(ins.getEstado().name());
            return dto;
        }).collect(Collectors.toList());
    }

    public List<Object[]> obtenerDeportistasNoInscritos() {
        return inscripcionRepository.obtenerVistaDeportistasNoInscritos();
    }

    public List<Object[]> obtenerDeportistasInscritos() {
        return inscripcionRepository.obtenerVistaDeportistasInscritos();
    }

    // Devuelve TODAS las facturas generadas para esta inscripción: la de
    // inscripción (periodo null) y cada mensualidad ya facturada (periodo
    // yyyy-MM). Antes devolvía solo una, porque solo podía existir una.
    public List<Factura> obtenerFacturasDeInscripcion(Integer inscripcionId) {
        if (!inscripcionRepository.existsById(inscripcionId)) {
            throw new RuntimeException("Inscripción no encontrada con ID: " + inscripcionId);
        }
        return facturaRepository.findByInscripcionId(inscripcionId);
    }

    public List<InscripcionDetalleDto> obtenerDetalleInscripcionesDTO() {
        return obtenerDetalleInscripciones().stream()
                .map(this::mapToDetalleDto)
                .collect(Collectors.toList());
    }

    public List<DeportistaNoInscritoDTO> obtenerDeportistasNoInscritosDTO() {
        return obtenerDeportistasNoInscritos().stream()
                .map(this::mapToNoInscritoDto)
                .collect(Collectors.toList());
    }

    public List<DeportistaInscritoDTO> obtenerDeportistasInscritosDTO() {
        return obtenerDeportistasInscritos().stream()
                .map(this::mapToInscritoDto)
                .collect(Collectors.toList());
    }

    // vista_inscripciones_detalle: inscripcion_id, deportista_id, deportista,
    // nivel,
    // fecha_inscripcion, fecha_vencimiento, estado, plan_pago, grupo_asignado,
    // documentos_completos
    private InscripcionDetalleDto mapToDetalleDto(Object[] row) {
        InscripcionDetalleDto dto = new InscripcionDetalleDto();
        dto.setInscripcionId(toLong(row[0]));
        dto.setDeportistaId(toLong(row[1]));
        dto.setDeportista((String) row[2]);
        dto.setNivel((String) row[3]);
        dto.setFechaInscripcion(toLocalDate(row[4]));
        dto.setFechaVencimiento(toLocalDate(row[5]));
        dto.setEstado((String) row[6]);
        dto.setPlanPago((String) row[7]);
        dto.setGrupoAsignado((String) row[8]);
        dto.setDocumentosCompletos(toBoolean(row[9]));
        return dto;
    }

    // vista_deportistas_no_inscritos: deportista_id, nombre_completo, nivel
    private DeportistaNoInscritoDTO mapToNoInscritoDto(Object[] row) {
        DeportistaNoInscritoDTO dto = new DeportistaNoInscritoDTO();
        dto.setDeportistaId(toInteger(row[0]));
        dto.setNombreCompleto((String) row[1]);
        dto.setNivel((String) row[2]);
        return dto;
    }

    // vista_deportistas_inscritos: deportista_id, nombre, apellidos, telefono,
    // fecha_nacimiento, genero, nivel, fecha_inscripcion, fecha_vencimiento,
    // estado_inscripcion, plan_pago, tipo_plan, valor_mensual, estado_deportista,
    // grupo_entrenamiento
    private DeportistaInscritoDTO mapToInscritoDto(Object[] row) {
        DeportistaInscritoDTO dto = new DeportistaInscritoDTO();
        dto.setDeportistaId(toInteger(row[0]));
        dto.setNombre((String) row[1]);
        dto.setApellidos((String) row[2]);
        dto.setTelefono((String) row[3]);
        dto.setFechaNacimiento(toLocalDate(row[4]));
        dto.setGenero((String) row[5]);
        dto.setNivel((String) row[6]);
        dto.setFechaInscripcion(toLocalDate(row[7]));
        dto.setFechaVencimiento(toLocalDate(row[8]));
        dto.setEstadoInscripcion((String) row[9]);
        dto.setPlanPago((String) row[10]);
        dto.setTipoPlan((String) row[11]);
        dto.setValorMensual(toBigDecimal(row[12]));
        dto.setEstadoDeportista((String) row[13]);
        dto.setGrupoEntrenamiento((String) row[14]);
        return dto;
    }

    private Integer toInteger(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private Long toLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null)
            return null;
        if (value instanceof BigDecimal)
            return (BigDecimal) value;
        return new BigDecimal(value.toString());
    }

    private LocalDate toLocalDate(Object value) {
        if (value == null)
            return null;
        if (value instanceof LocalDate)
            return (LocalDate) value;
        if (value instanceof java.sql.Date)
            return ((java.sql.Date) value).toLocalDate();
        return LocalDate.parse(value.toString());
    }

    private Boolean toBoolean(Object value) {
        if (value == null)
            return null;
        if (value instanceof Boolean)
            return (Boolean) value;
        if (value instanceof Number)
            return ((Number) value).intValue() != 0;
        return Boolean.parseBoolean(value.toString());
    }
}
