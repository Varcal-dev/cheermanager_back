
package com.varcal.cheermanager.Service.Persona;

import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.Utils.ClaveTemporal;
import com.varcal.cheermanager.Tenant.ReferenciasClub;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.DTO.Persona.PersonaDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaVistaDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaPerfilCompletoDTO;
import com.varcal.cheermanager.DTO.Persona.VincularDeportistaUsuarioDTO;
import com.varcal.cheermanager.DTO.Persona.ValidarDocumentoDTO;
import com.varcal.cheermanager.DTO.Persona.HistorialDeportistaEstadoDTO;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Models.Personas.HistorialDeportistaEstado;
import com.varcal.cheermanager.Utils.UsernameUtils;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository;
import com.varcal.cheermanager.repository.Personas.HistorialDeportistaEstadoRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaAcudienteRepository;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Service.File.FileStorageService;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Historiales.HistorialNivelDeportistaService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import com.varcal.cheermanager.security.AutorizacionCache;

@Service
public class PersonaService {

    @Autowired
    private RolRepository rolRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PersonaRepository personaRepository;

    @Autowired
    private VinculosPersonaService vinculos;

    @Autowired
    private CuentaAccesoService cuentaService;

    @Autowired
    private DeportistaRepository deportistaRepository;

    @Autowired
    private com.varcal.cheermanager.repository.Org_dep.NivelRepository nivelRepository;

    @Autowired
    private EntrenadorRepository entrenadorRepository;

    @Autowired
    private EstadoPersonaRepository estadoPersonaRepository;

    @Autowired
    private HistorialDeportistaEstadoRepository historialDeportistaEstadoRepository;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private HistorialNivelDeportistaService historialNivelDeportistaService;

    @Autowired
    private ReferenciasClub referencias;

    @Autowired
    private TenantLookupRepository tenantLookup;

    @Autowired
    private InscripcionRepository inscripcionRepository;

    @Autowired
    private DeportistaPerteneceGrupoRepository deportistaPerteneceGrupoRepository;

    @Autowired
    private DeportistaAcudienteRepository deportistaAcudienteRepository;

    /** Limite de deportistas activos segun el plan del club (V11). */
    @Autowired
    private SuscripcionService suscripcionService;

    /**
     * Estado "Retirado" buscado por NOMBRE (el catalogo estados_persona es global y
     * sus ids no
     * son un contrato: antes se usaba findById(2), que en el seed es "Inactivo").
     */
    EstadoPersona estadoRetirado() {
        return estadoPersonaRepository.findByEstado("Retirado")
                .orElseThrow(
                        () -> new RuntimeException("Estado 'Retirado' no encontrado en el catalogo estados_persona"));
    }

    // Método para registrar una nueva persona
    // ======================================
    // Este método recibe un DTO de Persona y lo convierte a una entidad Persona
    public Persona registrarPersona(PersonaDTO personaDTO) {
        // Mapear el DTO a la entidad Persona
        Persona persona = new Persona();
        persona.setNombre(personaDTO.getNombre());
        persona.setApellidos(personaDTO.getApellidos());
        persona.setDireccion(personaDTO.getDireccion());
        persona.setTelefono(personaDTO.getTelefono());
        persona.setFechaNacimiento(personaDTO.getFechaNacimiento());
        referencias.exigirGenero(personaDTO.getGeneroId());
        persona.setGeneroId(personaDTO.getGeneroId());

        // Guardar la persona en la base de datos
        return personaRepository.save(persona);
    }

    public Persona modificarPersona(Integer id, PersonaDTO personaDTO) {
        return personaRepository.findById(id).map(persona -> {
            persona.setNombre(personaDTO.getNombre());
            persona.setApellidos(personaDTO.getApellidos());
            persona.setDireccion(personaDTO.getDireccion());
            persona.setTelefono(personaDTO.getTelefono());
            persona.setFechaNacimiento(personaDTO.getFechaNacimiento());
            referencias.exigirGenero(personaDTO.getGeneroId());
            persona.setGeneroId(personaDTO.getGeneroId());
            return personaRepository.save(persona);
        }).orElseThrow(() -> new RuntimeException("Persona no encontrada con el ID: " + id));
    }

    public List<Persona> listarPersonas() {
        return personaRepository.findAll();
    }

    public List<Persona> buscarPersonasByNombre(String nombre) {
        return personaRepository.findByNombre(nombre); // Assuming you have this method in your repository
    }

    public void eliminarPersona(Integer id) {
        if (!personaRepository.existsById(id)) {
            throw new RuntimeException("Persona no encontrada con el ID: " + id);
        }
        personaRepository.deleteById(id);
    }

    // Método para registrar un deportista
    // ==========================================
    // Este método recibe un DTO de Deportista y lo convierte a una entidad
    // Deportista
    // @Transactional: guarda Persona + Deportista + Usuario en tres pasos. Si el
    // tercero falla (ej. username/email duplicado), los dos primeros deben
    // revertirse
    // para no dejar una Persona/Deportista huérfanos sin Usuario asociado.
    @Transactional
    public Deportista registrarDeportista(DeportistaDTO deportistaDTO) {
        // Plan del club: no se pueden registrar mas deportistas activos de los que permite (V11).
        suscripcionService.exigirCupoDeportista();

        // "1.117.500" y "1117500" son el mismo documento: se guarda siempre sin puntos, comas ni espacios.
        deportistaDTO.setNumeroDocumento(VinculosPersonaService.normalizarDocumento(deportistaDTO.getNumeroDocumento()));

        // Documento unico. Excepcion: si ya existe una ficha sin vinculo con el club (por ejemplo, quien compro en la
        // tienda como externo), esa misma ficha pasa a ser la del deportista y se actualiza con estos datos.
        Persona persona = vinculos.sinVinculo(deportistaDTO.getNumeroDocumento()).orElse(null);
        if (persona == null) {
            validarDocumentoEnRegistro(deportistaDTO.getNumeroDocumento());
            persona = new Persona();
        }

        // Registrar la persona
        persona.setNombre(deportistaDTO.getNombre());
        persona.setApellidos(deportistaDTO.getApellidos());
        persona.setNumeroDocumento(deportistaDTO.getNumeroDocumento());
        persona.setTipoDocumento(deportistaDTO.getTipoDocumento());
        persona.setDireccion(deportistaDTO.getDireccion());
        persona.setTelefono(deportistaDTO.getTelefono());
        persona.setFechaNacimiento(deportistaDTO.getFechaNacimiento());
        referencias.exigirGenero(deportistaDTO.getGeneroId());
        persona.setGeneroId(deportistaDTO.getGeneroId());
        Persona personaGuardada = personaRepository.save(persona);

        // Registrar el deportista
        Deportista deportista = new Deportista();
        deportista.setPersona(personaGuardada);
        EstadoPersona estado = estadoPersonaRepository.findById(deportistaDTO.getEstadoId())
                .orElseThrow(() -> new RuntimeException("Estado no encontrado"));
        deportista.setEstado(estado);
        deportista.setAltura(deportistaDTO.getAltura());
        deportista.setPeso(deportistaDTO.getPeso());
        // El nivel del club es opcional al registrar: se define despues de evaluar (0/null = sin nivel).
        Integer nivelInicial = deportistaDTO.getNivelActualId() == null || deportistaDTO.getNivelActualId() <= 0
                ? null : deportistaDTO.getNivelActualId();
        referencias.exigirNivel(nivelInicial);
        referencias.exigirConvenio(deportistaDTO.getConvenioId());
        deportista.setNivelActualId(nivelInicial);
        deportista.setFechaRegistro(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        deportista.setContactoEmergencia(deportistaDTO.getContactoEmergencia());
        deportista.setConvenioId(deportistaDTO.getConvenioId());
        Deportista deportistaGuardado = deportistaRepository.save(deportista);

        // El registro es el "alta" del deportista: queda en el historial de estados para el dashboard.
        registrarCambioEstado(deportistaGuardado, null, estado, null, "Registro del deportista");

        // Dejar constancia del nivel inicial en el historial, para que la línea de
        // tiempo del deportista arranque desde el día 0 y no desde el primer cambio.
        if (deportistaGuardado.getNivelActualId() != null) {
            historialNivelDeportistaService.registrarCambio(
                    deportistaGuardado.getId(),
                    deportistaGuardado.getNivelActualId(),
                    deportistaGuardado.getFechaRegistro(),
                    "Nivel inicial al registrar el deportista");
        }

        // Registrar al deportista como usuario
        // Registrar al deportista como usuario
        String username = cuentaService.generarUsername(
                deportistaDTO.getNombre(),
                deportistaDTO.getApellidos());
        String email = username + "@cheermanager.com";
        // Clave aleatoria que nadie conoce: antes era "0000" para todos (cualquiera que
        // adivinara el usuario entraba).
        // El admin entrega una clave temporal con POST
        // /api/usuario/{id}/clave-temporal.
        String password = ClaveTemporal.generar();

        Rol rolDeportista = rolRepository.findByNombre("Deportista")
                .orElseThrow(() -> new RuntimeException("El rol 'Deportista' no existe en la base de datos"));

        cuentaService.registrarUsuario(personaGuardada, username, email, password, rolDeportista.getId(), true);

        return deportistaGuardado;
    }

    // Método para modificar un deportista
    // @Transactional: actualiza Persona, registra cambio de estado en el historial
    // y actualiza Deportista. Las tres operaciones deben aplicarse juntas o no
    // aplicarse.
    @Transactional
    public Deportista modificarDeportista(Integer id, DeportistaDTO deportistaDTO) {
        return deportistaRepository.findById(id).map(deportista -> {
            Persona persona = deportista.getPersona();
            exigirVersionVigente(deportista, persona, deportistaDTO);

            deportistaDTO.setNumeroDocumento(VinculosPersonaService.normalizarDocumento(deportistaDTO.getNumeroDocumento()));

            // Validar documento único si está siendo modificado
            if (deportistaDTO.getNumeroDocumento() != null && !deportistaDTO.getNumeroDocumento().isEmpty()) {
                validarDocumentoEnModificacion(persona.getId(), deportistaDTO.getNumeroDocumento());
            }

            persona.setNombre(deportistaDTO.getNombre());
            persona.setApellidos(deportistaDTO.getApellidos());
            persona.setNumeroDocumento(deportistaDTO.getNumeroDocumento());
            persona.setTipoDocumento(deportistaDTO.getTipoDocumento());
            persona.setDireccion(deportistaDTO.getDireccion());
            persona.setTelefono(deportistaDTO.getTelefono());
            persona.setFechaNacimiento(deportistaDTO.getFechaNacimiento());
            referencias.exigirGenero(deportistaDTO.getGeneroId());
            persona.setGeneroId(deportistaDTO.getGeneroId());
            personaRepository.save(persona);

            // Registrar cambio de estado si es que hay
            EstadoPersona estadoAnterior = deportista.getEstado();
            EstadoPersona estado = estadoPersonaRepository.findById(deportistaDTO.getEstadoId())
                    .orElseThrow(() -> new RuntimeException("Estado no encontrado"));

            if (!estado.getId().equals(estadoAnterior.getId())) {
                // Entrar o salir de "Retirado" tiene efectos (inscripcion, grupo, usuario) que
                // solo aplican
                // eliminarDeportista y reactivarDeportista: cambiarlo a mano dejaria datos
                // incoherentes
                // (p. ej. "Retirado" con inscripcion activa que sigue facturando).
                Integer idRetirado = estadoRetirado().getId();
                if (estado.getId().equals(idRetirado)) {
                    throw new RuntimeException(
                            "Para retirar a un deportista usa la opcion Retirar: cierra su inscripcion, lo saca del grupo y desactiva su usuario");
                }
                if (estadoAnterior.getId().equals(idRetirado)) {
                    throw new RuntimeException(
                            "Para volver a activar a un deportista retirado usa la opcion Reactivar");
                }
                registrarCambioEstado(deportista, estadoAnterior, estado, null, null);
            }

            // Registrar cambio de nivel si es que hay, siguiendo el mismo patrón que
            // el cambio de estado de arriba. Se compara contra el nivel que tenía el
            // deportista ANTES de tocar el campo (nivelAnteriorId), y solo se deja
            // constancia en el historial si de verdad hubo un cambio.
            Integer nivelAnteriorId = deportista.getNivelActualId();
            Integer nivelNuevoId = deportistaDTO.getNivelActualId() == null || deportistaDTO.getNivelActualId() <= 0
                    ? null : deportistaDTO.getNivelActualId();
            boolean huboCambioDeNivel = nivelNuevoId != null && !nivelNuevoId.equals(nivelAnteriorId);

            referencias.exigirNivel(nivelNuevoId);
            referencias.exigirConvenio(deportistaDTO.getConvenioId());
            deportista.setEstado(estado);
            deportista.setAltura(deportistaDTO.getAltura());
            deportista.setPeso(deportistaDTO.getPeso());
            deportista.setNivelActualId(nivelNuevoId);
            deportista.setFechaRegistro(deportistaDTO.getFechaRegistro());
            deportista.setContactoEmergencia(deportistaDTO.getContactoEmergencia());
            deportista.setConvenioId(deportistaDTO.getConvenioId());
            Deportista deportistaActualizado = deportistaRepository.save(deportista);

            if (huboCambioDeNivel) {
                historialNivelDeportistaService.registrarCambio(
                        deportistaActualizado.getId(),
                        nivelNuevoId,
                        null, // fechaCambio null -> el service usa com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()
                        "Cambio de nivel vía modificación de deportista");
            }

            return deportistaActualizado;
        }).orElseThrow(() -> new RuntimeException("Deportista no encontrado con el ID: " + id));
    }

    /**
     * Concurrencia optimista: si el formulario trae las versiones que leyo y ya no coinciden, otro usuario guardo
     * antes y este guardado pisaria su cambio (estado, nivel, convenio...). Se rechaza con un conflicto (409).
     * Si el cliente no envia versiones (null) no se exige nada, como antes.
     */
    private void exigirVersionVigente(Deportista deportista, Persona persona, DeportistaDTO dto) {
        boolean deportistaCambio = dto.getVersion() != null && !dto.getVersion().equals(deportista.getVersion());
        boolean personaCambio = dto.getPersonaVersion() != null && !dto.getPersonaVersion().equals(persona.getVersion());
        if (deportistaCambio || personaCambio) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Deportista.class, deportista.getId());
        }
    }

    // Método para validar si un documento de identidad está disponible (único)
    public ValidarDocumentoDTO validarDocumentoUnico(String numeroDocumento) {
        if (numeroDocumento == null || numeroDocumento.trim().isEmpty()) {
            return new ValidarDocumentoDTO(false, "El número de documento no puede estar vacío");
        }

        java.util.Optional<Persona> suelta = vinculos.sinVinculo(numeroDocumento);
        if (suelta.isPresent()) {
            // Se dice a nombre de quien esta: si el documento se escribio mal, aqui se nota antes de guardar.
            return new ValidarDocumentoDTO(true, "El documento " + numeroDocumento + " ya tiene una ficha sin"
                    + " inscripción a nombre de " + suelta.get().getNombre() + " " + suelta.get().getApellidos()
                    + " (por ejemplo, de una compra en la tienda). Si es la misma persona, al registrar se usará esa"
                    + " ficha con los datos de este formulario");
        }

        java.util.Optional<Persona> persona = vinculos.porDocumento(numeroDocumento);
        if (persona.isPresent()) {
            return new ValidarDocumentoDTO(false, "El documento " + numeroDocumento + " ya está registrado");
        }

        return new ValidarDocumentoDTO(true, "El documento " + numeroDocumento + " está disponible");
    }

    // Validación en el registro de deportista
    private void validarDocumentoEnRegistro(String numeroDocumento) {
        if (numeroDocumento != null && !numeroDocumento.trim().isEmpty()) {
            java.util.Optional<Persona> persona = vinculos.porDocumento(numeroDocumento);
            if (persona.isPresent()) {
                throw new RuntimeException("El documento " + numeroDocumento + " ya está registrado en el sistema");
            }
        }
    }

    // Validación en la modificación de deportista
    private void validarDocumentoEnModificacion(Integer personaId, String numeroDocumento) {
        if (numeroDocumento != null && !numeroDocumento.trim().isEmpty()) {
            java.util.Optional<Persona> persona = vinculos.porDocumento(numeroDocumento);
            if (persona.isPresent() && !persona.get().getId().equals(personaId)) {
                throw new RuntimeException(
                        "El documento " + numeroDocumento + " ya está registrado en otro deportista");
            }
        }
    }

    // Método para registrar cambios de estado en el historial
    private void registrarCambioEstado(Deportista deportista, EstadoPersona estadoAnterior,
            EstadoPersona estadoNuevo, Integer usuarioId, String motivo) {
        // No registrar si el estado no cambió
        if (estadoAnterior != null && estadoAnterior.getId().equals(estadoNuevo.getId())) {
            return;
        }

        HistorialDeportistaEstado historial = new HistorialDeportistaEstado();
        historial.setDeportista(deportista);
        historial.setEstadoAnterior(estadoAnterior);
        historial.setEstadoNuevo(estadoNuevo);
        historial.setFechaCambio(LocalDateTime.now(java.time.ZoneId.of("America/Bogota")));
        historial.setUsuarioId(usuarioId);
        historial.setMotivoCambio(motivo);
        historialDeportistaEstadoRepository.save(historial);
    }

    // Método para eliminar un deportista
    // @Transactional: cambia estado + escribe historial + desactiva usuario.
    // Si falla el último paso, no queremos que el deportista quede marcado como
    // "Retirado" con su usuario todavía activo.
    @Transactional
    public void eliminarDeportista(Integer deportistaId) {

        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado"));

        EstadoPersona estadoRetirado = estadoRetirado();

        // Registrar el cambio de estado en el historial
        registrarCambioEstado(deportista, deportista.getEstado(), estadoRetirado, null,
                "Deportista retirado del club");

        deportista.setEstado(estadoRetirado);
        deportistaRepository.save(deportista);

        // Regla de negocio: al retirar se CIERRA la inscripcion (deja de generar cobros
        // mensuales)
        // y se SACA del grupo (membresia con fechaFin = hoy, se conserva el historial).
        // Las facturas ya emitidas se dejan tal cual: la deuda pendiente sigue visible
        // en cartera.
        for (Inscripcion inscripcion : inscripcionRepository.findByDeportistaIdAndEstado(
                deportista.getId(), Inscripcion.EstadoInscripcion.Activa)) {
            inscripcion.setEstado(Inscripcion.EstadoInscripcion.Inactiva);
            inscripcionRepository.save(inscripcion);
        }
        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        for (DeportistaPerteneceGrupo membresia : deportistaPerteneceGrupoRepository
                .findByDeportistaIdAndFechaFinIsNull(deportista.getId())) {
            membresia.setFechaFin(hoy);
            deportistaPerteneceGrupoRepository.save(membresia);
        }

        // Desactivar usuario (si lo tiene: no todos los deportistas tienen usuario)
        userRepository.findByPersona(deportista.getPersona()).ifPresent(usuario -> {
            usuario.setActivo(false);
            userRepository.save(usuario);
            AutorizacionCache.olvidarUsuario(usuario.getId());
        });
    }

    /** Resultado de reactivar a un deportista retirado. */
    public record ReactivacionResultado(Integer deportistaId, String estado, boolean usuarioReactivado,
            boolean requiereMatricula) {
    }

    /**
     * Reactivacion de un deportista RETIRADO (el retiro fue por error o vuelve al
     * club).
     * - Estado -> "Activo", con registro en el historial de estados (y el motivo,
     * si se indica).
     * - Su usuario (si tenia) se vuelve a activar; conserva su clave.
     * - NO se reabre la inscripcion ni se devuelve al grupo: el retiro cerro la
     * inscripcion y la membresia
     * del grupo (con historial) y una inscripcion implica cobros, asi que se hace
     * con una matricula nueva
     * (asistente de Inscripciones o solicitud desde el portal). Las facturas del
     * retiro siguen como estaban.
     */
    @Transactional
    public ReactivacionResultado reactivarDeportista(Integer deportistaId, String motivo) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado"));

        EstadoPersona retirado = estadoRetirado();
        if (deportista.getEstado() == null || !retirado.getId().equals(deportista.getEstado().getId())) {
            throw new RuntimeException("Solo se puede reactivar a un deportista en estado Retirado");
        }
        // Reactivar suma un deportista activo: tambien cuenta contra el limite del plan (V11).
        suscripcionService.exigirCupoDeportista();

        EstadoPersona activo = estadoPersonaRepository.findByEstado("Activo")
                .orElseThrow(
                        () -> new RuntimeException("Estado 'Activo' no encontrado en el catalogo estados_persona"));

        String m = (motivo == null || motivo.isBlank()) ? "Deportista reactivado"
                : "Deportista reactivado: " + motivo.trim();
        if (m.length() > 255) {
            m = m.substring(0, 255);
        }
        registrarCambioEstado(deportista, deportista.getEstado(), activo, null, m);
        deportista.setEstado(activo);
        deportistaRepository.save(deportista);

        int usuarios = userRepository.reactivarPorPersona(deportista.getPersona().getId(),
                com.varcal.cheermanager.Tenant.TenantContext.require());

        boolean tieneInscripcionActiva = !inscripcionRepository
                .findByDeportistaIdAndEstado(deportista.getId(), Inscripcion.EstadoInscripcion.Activa).isEmpty();
        return new ReactivacionResultado(deportista.getId(), activo.getEstado(), usuarios > 0, !tieneInscripcionActiva);
    }

}
