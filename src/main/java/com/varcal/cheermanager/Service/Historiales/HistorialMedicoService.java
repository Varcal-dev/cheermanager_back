package com.varcal.cheermanager.Service.Historiales;

import com.varcal.cheermanager.DTO.Persona.HistorialMedicoDTO;
import com.varcal.cheermanager.Models.Historiales.HistorialMedico;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Service.Consentimientos.ConsentimientoService;
import com.varcal.cheermanager.repository.Historiales.HistorialMedicoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
public class HistorialMedicoService {

    @Autowired
    private HistorialMedicoRepository historialMedicoRepository;

    @Autowired
    private PersonaRepository personaRepository;

    @Autowired
    private ConsentimientoService consentimientoService;

    @Autowired
    private DeportistaRepository deportistaRepository;

    // --- Métodos pensados para el controller de deportistas: reciben
    // deportistaId y resuelven personaId internamente, igual que ya hacen
    // HistorialNivelDeportistaService y HistorialPlanesDeportistaService.
    // Antes el controller mandaba deportistaId disfrazado de personaId. ---

    public HistorialMedicoDTO crearHistorialMedicoDeDeportista(Integer deportistaId, HistorialMedicoDTO dto) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));
        dto.setPersonaId(deportista.getPersona().getId());
        return crearHistorialMedico(dto);
    }

    public Page<HistorialMedicoDTO> obtenerHistorialMedicoPorDeportista(Integer deportistaId, Pageable pageable) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));
        return obtenerHistorialMedicoPorPersona(deportista.getPersona().getId(), pageable);
    }

    public HistorialMedicoDTO crearHistorialMedico(HistorialMedicoDTO dto) {
        Persona persona = personaRepository.findById(dto.getPersonaId())
                .orElseThrow(() -> new RuntimeException("Persona no encontrada"));

        // Datos sensibles de salud (Ley 1581): con app.consentimientos.exigir-salud=true exige autorizacion vigente.
        consentimientoService.exigirConsentimientoSalud(persona.getId());

        HistorialMedico historial = new HistorialMedico();
        historial.setPersona(persona);
        historial.setDescripcion(dto.getDescripcion());
        historial.setFechaRegistro(dto.getFechaRegistro());
        historial.setTipoRegistro(dto.getTipoRegistro());
        historial.setGravedad(dto.getGravedad());
        historial.setMedicoTratante(dto.getMedicoTratante());

        HistorialMedico saved = historialMedicoRepository.save(historial);
        return convertToDTO(saved);
    }

    public Page<HistorialMedicoDTO> obtenerHistorialMedicoPorPersona(Integer personaId, Pageable pageable) {
        if (consentimientoService.saludOculta(personaId)) {
            return Page.empty(pageable);
        }
        Page<HistorialMedico> page = historialMedicoRepository.findByPersonaId(personaId, pageable);
        return page.map(this::convertToDTO);
    }

    // Vista de club completo (todas las personas a la vez), con filtros
    // combinables. Antes no existía ninguna forma de listar más allá de "por
    // persona" — la página /historial-medico del front vivía enteramente de
    // datos de ejemplo por esto.
    public Page<HistorialMedicoDTO> listarTodos(String tipoRegistro, String gravedad, String q,
            LocalDate desde, LocalDate hasta, Pageable pageable) {

        Specification<HistorialMedico> spec = Specification.where(null);

        if (tipoRegistro != null && !tipoRegistro.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("tipoRegistro"), tipoRegistro));
        }
        if (gravedad != null && !gravedad.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("gravedad"), gravedad));
        }
        if (desde != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("fechaRegistro"), desde));
        }
        if (hasta != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("fechaRegistro"), hasta));
        }
        if (q != null && !q.isBlank()) {
            String like = "%" + q.toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("persona").get("nombre")), like),
                    cb.like(cb.lower(root.get("persona").get("apellidos")), like),
                    cb.like(cb.lower(root.get("descripcion")), like)));
        }

        spec = spec.and(soloConSaludVisible());
        return historialMedicoRepository.findAll(spec, pageable).map(this::convertToDTO);
    }

    /**
     * Decision 5: no salen los registros de quien revoco su autorizacion de salud (ni, si el club la exige, de quien
     * no la tiene). Subconsultas sobre consentimientos para que la paginacion siga siendo correcta.
     */
    private Specification<HistorialMedico> soloConSaludVisible() {
        boolean exige = consentimientoService.exigenciaSaludActiva();
        return (root, query, cb) -> {
            jakarta.persistence.criteria.Subquery<Integer> vigente = query.subquery(Integer.class);
            jakarta.persistence.criteria.Root<com.varcal.cheermanager.Models.Consentimientos.Consentimiento> v =
                    vigente.from(com.varcal.cheermanager.Models.Consentimientos.Consentimiento.class);
            vigente.select(v.get("id")).where(cb.equal(v.get("titular"), root.get("persona")),
                    cb.equal(v.get("tipo"), com.varcal.cheermanager.Models.Consentimientos.Consentimiento.Tipo.DATOS_SALUD),
                    cb.isNull(v.get("fechaRevocado")));
            if (exige) {
                return cb.exists(vigente);
            }
            jakarta.persistence.criteria.Subquery<Integer> revocado = query.subquery(Integer.class);
            jakarta.persistence.criteria.Root<com.varcal.cheermanager.Models.Consentimientos.Consentimiento> r =
                    revocado.from(com.varcal.cheermanager.Models.Consentimientos.Consentimiento.class);
            revocado.select(r.get("id")).where(cb.equal(r.get("titular"), root.get("persona")),
                    cb.equal(r.get("tipo"), com.varcal.cheermanager.Models.Consentimientos.Consentimiento.Tipo.DATOS_SALUD),
                    cb.isNotNull(r.get("fechaRevocado")));
            return cb.or(cb.exists(vigente), cb.not(cb.exists(revocado)));
        };
    }

    public Optional<HistorialMedicoDTO> obtenerHistorialMedicoPorId(Integer id) {
        return historialMedicoRepository.findById(id)
                .filter(h -> !consentimientoService.saludOculta(h.getPersona().getId()))
                .map(this::convertToDTO);
    }

    public HistorialMedicoDTO actualizarHistorialMedico(Integer id, HistorialMedicoDTO dto) {
        HistorialMedico historial = historialMedicoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Historial médico no encontrado"));

        historial.setDescripcion(dto.getDescripcion());
        historial.setFechaRegistro(dto.getFechaRegistro());
        historial.setTipoRegistro(dto.getTipoRegistro());
        historial.setGravedad(dto.getGravedad());
        historial.setMedicoTratante(dto.getMedicoTratante());

        HistorialMedico saved = historialMedicoRepository.save(historial);
        return convertToDTO(saved);
    }

    public void eliminarHistorialMedico(Integer id) {
        if (!historialMedicoRepository.existsById(id)) {
            throw new RuntimeException("Historial médico no encontrado");
        }
        historialMedicoRepository.deleteById(id);
    }

    private HistorialMedicoDTO convertToDTO(HistorialMedico historial) {
        HistorialMedicoDTO dto = new HistorialMedicoDTO();
        dto.setId(historial.getId());
        dto.setPersonaId(historial.getPersona().getId());
        dto.setPersonaNombre(historial.getPersona().getNombre());
        dto.setPersonaApellidos(historial.getPersona().getApellidos());
        dto.setDescripcion(historial.getDescripcion());
        dto.setFechaRegistro(historial.getFechaRegistro());
        dto.setTipoRegistro(historial.getTipoRegistro());
        dto.setGravedad(historial.getGravedad());
        dto.setMedicoTratante(historial.getMedicoTratante());
        return dto;
    }

    public boolean tieneCondicionActiva(Integer personaId) {
        if (consentimientoService.saludOculta(personaId)) {
            return false;
        }
        LocalDate hace30Dias = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().minusDays(30);
        List<HistorialMedico> recientes = historialMedicoRepository
                .findByPersonaIdAndFechaRegistroAfterAndGravedadIsNotNull(personaId, hace30Dias);
        return !recientes.isEmpty();
    }
}