
package com.varcal.cheermanager.Service.Persona;

import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.Utils.ClaveTemporal;
import com.varcal.cheermanager.Tenant.ReferenciasClub;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.DTO.Persona.EntrenadorDTO;
import com.varcal.cheermanager.DTO.Persona.PersonaDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaVistaDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaPerfilCompletoDTO;
import com.varcal.cheermanager.DTO.Persona.VincularDeportistaUsuarioDTO;
import com.varcal.cheermanager.DTO.Persona.ValidarDocumentoDTO;
import com.varcal.cheermanager.DTO.Persona.HistorialDeportistaEstadoDTO;
import com.varcal.cheermanager.DTO.Persona.UploadFotoDTO;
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
    private EstadoPersona estadoRetirado() {
        return estadoPersonaRepository.findByEstado("Retirado")
                .orElseThrow(
                        () -> new RuntimeException("Estado 'Retirado' no encontrado en el catalogo estados_persona"));
    }

    public String generarUsername(String nombre, String apellidos) {

        String primerNombre = UsernameUtils.primerToken(nombre);
        String primerApellido = UsernameUtils.primerToken(apellidos);

        String base = UsernameUtils.normalizar(primerNombre)
                + "." + UsernameUtils.normalizar(primerApellido);

        long count = tenantLookup.contarUsernamesConPrefijo(base); // global: el username es unico entre clubes
        String username = base + "_" + (count + 1);
        return username;
    }

    // Método para registrar un nuevo usuario ======================================
    // @Transactional: si existsByUsername/existsByEmail o el save fallan luego de
    // que otra parte del flujo ya guardó datos relacionados, todo debe revertirse
    // junto.
    @Transactional
    public Usuario registrarUsuario(Persona persona, String username, String email, String password, Integer rolId) {
        return registrarUsuario(persona, username, email, password, rolId, false);
    }

    /**
     * requiereCambioPassword=true cuando la clave es temporal (autogenerada):
     * obliga a cambiarla en el primer ingreso.
     */
    @Transactional
    public Usuario registrarUsuario(Persona persona, String username, String email, String password, Integer rolId,
            boolean requiereCambioPassword) {
        // Verificar si el username o email ya existen
        if (tenantLookup.usernameExisteEnAlgunClub(username)) {
            throw new RuntimeException("El nombre de usuario ya está en uso");
        }
        if (tenantLookup.emailExisteEnAlgunClub(email)) {
            throw new RuntimeException("El correo electrónico ya está en uso");
        }

        // Rol solicitado (antes se ignoraba rolId y siempre quedaba DEPORTISTA, de modo
        // que
        // el admin no podia crear usuarios con otro rol). Sin rolId se mantiene el
        // default.
        Rol rol = (rolId != null)
                ? rolRepository.findById(rolId)
                        .orElseThrow(() -> new RuntimeException("El rol con ID '" + rolId + "' no existe"))
                : rolRepository.findByNombre("Deportista")
                        .orElseThrow(() -> new RuntimeException("El rol 'Deportista' no existe en la base de datos"));

        // Crear el usuario
        Usuario usuario = new Usuario();
        usuario.setUsername(username);
        usuario.setPasswordHash(BCrypt.hashpw(password, BCrypt.gensalt())); // Hashear la contraseña
        usuario.setEmail(email);
        usuario.setRol(rol);
        usuario.setActivo(true);
        usuario.setPersona(persona);
        usuario.setUltimoAcceso(null); // Inicialmente no hay acceso
        // Forzamos cambio de contraseña cuando se crea con la contraseña por defecto
        // "0000".
        // Si en el futuro se permite definir una contraseña real al registrar, ajustar
        // esta bandera.
        usuario.setRequiereCambioPassword(requiereCambioPassword);
        return userRepository.save(usuario);
    }

    /**
     * El admin del club genera una clave temporal para un usuario de SU club
     * (userRepository esta filtrado por club).
     * Devuelve la clave UNA sola vez; el usuario debera cambiarla al ingresar.
     * Desbloquea la cuenta.
     * Las sesiones ya abiertas no se cierran, pero solo pueden cambiar la clave (ver JwtTokenFilter).
     */
    @Transactional
    public String restablecerClaveTemporal(Long usuarioId) {
        Usuario u = userRepository.findById(usuarioId)
                .orElseThrow(() -> new RuntimeException("Usuario no encontrado"));
        String clave = ClaveTemporal.generar();
        u.setPasswordHash(BCrypt.hashpw(clave, BCrypt.gensalt()));
        u.setRequiereCambioPassword(true);
        u.setBloqueado(false);
        u.setBloqueadoHasta(null);
        u.setIntentosFallidos(0);
        u.setTokenResetPassword(null);
        u.setTokenResetPasswordExpiracion(null);
        userRepository.save(u);
        // Las sesiones abiertas quedan obligadas a cambiarla.
        com.varcal.cheermanager.security.AutorizacionCache.olvidarUsuario(u.getId());
        return clave;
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
        String username = generarUsername(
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

        registrarUsuario(personaGuardada, username, email, password, rolDeportista.getId(), true);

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

    // Método para listar todos los deportistas
    public List<Deportista> listarDeportistas() {
        return deportistaRepository.findAll();
    }

    // Método para listar deportistas con detalles
    /**
     * Busqueda ligera por nombre y apellidos (paleta de comandos). Menos de 2 letras devuelve vacio; el tope es 20.
     * Reemplaza descargar el listado completo en cada busqueda.
     */
    @Transactional(readOnly = true)
    public List<com.varcal.cheermanager.DTO.Persona.DeportistaBusquedaDTO> buscarDeportistas(String q, int limite) {
        String texto = q == null ? "" : q.trim();
        if (texto.length() < 2) {
            return List.of();
        }
        int max = Math.min(Math.max(limite, 1), 20);
        List<Deportista> encontrados = deportistaRepository.buscarPorNombre(texto,
                org.springframework.data.domain.PageRequest.of(0, max));
        if (encontrados.isEmpty()) {
            return List.of();
        }
        // Los niveles son un catalogo pequeno del club: se resuelven por id sin un JOIN adicional.
        java.util.Map<Integer, String> niveles = nivelRepository.findAll().stream()
                .collect(Collectors.toMap(n -> n.getId(), n -> n.getNombre(), (a, b) -> a));
        return encontrados.stream()
                .map(d -> new com.varcal.cheermanager.DTO.Persona.DeportistaBusquedaDTO(
                        d.getId(), d.getPersona().getId(), d.getPersona().getNombre(), d.getPersona().getApellidos(),
                        d.getNivelActualId() == null ? null : niveles.get(d.getNivelActualId())))
                .collect(Collectors.toList());
    }

    /** Lista minima (id, persona, nombre, apellidos) de todos los deportistas, para llenar selectores. */
    @Transactional(readOnly = true)
    public List<com.varcal.cheermanager.DTO.Persona.DeportistaOpcionDTO> listarDeportistasOpciones() {
        return deportistaRepository.listarParaOpciones().stream()
                .map(d -> new com.varcal.cheermanager.DTO.Persona.DeportistaOpcionDTO(
                        d.getId(), d.getPersona().getId(), d.getPersona().getNombre(), d.getPersona().getApellidos()))
                .collect(Collectors.toList());
    }

    public List<DeportistaVistaDTO> listarDeportistasConDetalles() {
        List<Object[]> resultados = deportistaRepository.obtenerDeportistasConDetalles();

        // Mapear los resultados al DTO
        List<DeportistaVistaDTO> lista = resultados.stream().map(obj -> {
            DeportistaVistaDTO dto = new DeportistaVistaDTO();
            dto.setDeportistaId((Integer) obj[0]);
            dto.setPersonaId((Integer) obj[1]);
            dto.setNombre((String) obj[2]);
            dto.setApellidos((String) obj[3]);
            dto.setDireccion((String) obj[4]);
            dto.setTelefono((String) obj[5]);

            // Convertir java.sql.Date a java.time.LocalDate
            dto.setFechaNacimiento(obj[6] != null ? ((java.sql.Date) obj[6]).toLocalDate() : null);
            dto.setGeneroId((Integer) obj[7]);
            dto.setGenero((String) obj[8]);

            // Nuevos campos: altura y peso
            dto.setAltura(obj[9] != null ? ((Number) obj[9]).floatValue() : null);
            dto.setPeso(obj[10] != null ? ((Number) obj[10]).floatValue() : null);

            dto.setFechaRegistro(obj[11] != null ? ((java.sql.Date) obj[11]).toLocalDate() : null);
            dto.setContactoEmergencia((String) obj[12]);
            dto.setEstadoId((Integer) obj[13]);
            dto.setEstadoNombre((String) obj[14]);
            dto.setNivelActualId((Integer) obj[15]);
            dto.setNivelNombre((String) obj[16]);
            dto.setConvenioId((Integer) obj[17]);
            dto.setConvenioNombre((String) obj[18]);
            return dto;
        }).collect(Collectors.toList());
        completarGruposYAcudientes(lista);
        return lista;
    }

    /**
     * Agrega a cada fila los grupos vigentes y si tiene acudiente, con dos consultas para todo el club
     * (sin una consulta por deportista).
     */
    private void completarGruposYAcudientes(List<DeportistaVistaDTO> lista) {
        if (lista.isEmpty()) {
            return;
        }
        java.util.Map<Integer, List<String>> gruposPorDeportista = new java.util.HashMap<>();
        for (Object[] fila : deportistaPerteneceGrupoRepository.gruposVigentesPorDeportista()) {
            gruposPorDeportista.computeIfAbsent((Integer) fila[0], k -> new java.util.ArrayList<>())
                    .add((String) fila[1]);
        }
        java.util.Set<Integer> conAcudiente = new java.util.HashSet<>(
                deportistaAcudienteRepository.idsDeportistasConAcudiente());
        for (DeportistaVistaDTO dto : lista) {
            List<String> g = gruposPorDeportista.getOrDefault(dto.getDeportistaId(), List.of());
            g = new java.util.ArrayList<>(g);
            java.util.Collections.sort(g);
            dto.setGrupos(g);
            dto.setTieneAcudiente(conAcudiente.contains(dto.getDeportistaId()));
        }
    }

    // Método para listar deportistas con filtros (estado, nivel, grupo)
    public List<DeportistaVistaDTO> listarDeportistasConFiltros(Integer estadoId, Integer nivelId, Integer grupoId) {
        List<Deportista> deportistas = deportistaRepository.findByFiltros(estadoId, nivelId, grupoId);

        if (deportistas.isEmpty()) {
            return List.of();
        }

        // Mapear entidades a DTOs
        List<DeportistaVistaDTO> lista = deportistas.stream().map(deportista -> {
            DeportistaVistaDTO dto = new DeportistaVistaDTO();
            Persona persona = deportista.getPersona();

            dto.setDeportistaId(deportista.getId());
            dto.setPersonaId(persona.getId());
            dto.setNombre(persona.getNombre());
            dto.setApellidos(persona.getApellidos());
            dto.setDireccion(persona.getDireccion());
            dto.setTelefono(persona.getTelefono());
            dto.setFechaNacimiento(persona.getFechaNacimiento());
            dto.setGeneroId(persona.getGeneroId());
            dto.setAltura(deportista.getAltura() != null ? deportista.getAltura().floatValue() : null);
            dto.setPeso(deportista.getPeso() != null ? deportista.getPeso().floatValue() : null);
            dto.setFechaRegistro(deportista.getFechaRegistro());
            dto.setContactoEmergencia(deportista.getContactoEmergencia());

            if (deportista.getEstado() != null) {
                dto.setEstadoId(deportista.getEstado().getId());
                dto.setEstadoNombre(deportista.getEstado().getEstado());
            }

            dto.setNivelActualId(deportista.getNivelActualId());
            dto.setConvenioId(deportista.getConvenioId());

            return dto;
        }).collect(Collectors.toList());
        completarGruposYAcudientes(lista);
        return lista;
    }

    // Método para obtener el perfil completo del deportista
    public DeportistaPerfilCompletoDTO obtenerPerfilCompleto(Integer deportistaId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        DeportistaPerfilCompletoDTO perfil = new DeportistaPerfilCompletoDTO();
        Persona persona = deportista.getPersona();

        // Datos personales
        perfil.setDeportistaId(deportista.getId());
        perfil.setPersonaId(persona.getId());
        perfil.setNombre(persona.getNombre());
        perfil.setApellidos(persona.getApellidos());
        perfil.setDireccion(persona.getDireccion());
        perfil.setTelefono(persona.getTelefono());
        perfil.setFechaNacimiento(persona.getFechaNacimiento());
        perfil.setGeneroId(persona.getGeneroId());

        // Datos deportivos
        perfil.setAltura(deportista.getAltura() != null ? deportista.getAltura().floatValue() : null);
        perfil.setPeso(deportista.getPeso() != null ? deportista.getPeso().floatValue() : null);
        perfil.setFechaRegistro(deportista.getFechaRegistro());
        perfil.setContactoEmergencia(deportista.getContactoEmergencia());

        if (deportista.getEstado() != null) {
            perfil.setEstadoId(deportista.getEstado().getId());
            perfil.setEstadoNombre(deportista.getEstado().getEstado());
        }

        perfil.setNivelActualId(deportista.getNivelActualId());
        perfil.setConvenioId(deportista.getConvenioId());

        // Información del usuario vinculado
        Usuario usuario = userRepository.findByPersona(persona).orElse(null);
        if (usuario != null) {
            perfil.setUsuarioId(usuario.getId());
            perfil.setUsername(usuario.getUsername());
            perfil.setEmail(usuario.getEmail());
            perfil.setUsuarioActivo(usuario.getActivo());
            perfil.setUltimoAcceso(usuario.getUltimoAcceso());

            // Roles del usuario
            List<String> roleNames = usuario.getRoles() != null ? usuario.getRoles().stream()
                    .map(Rol::getNombre)
                    .collect(Collectors.toList()) : List.of();
            perfil.setRoles(roleNames);

            // Permisos del usuario
            List<String> permisos = usuario.getRoles() != null ? usuario.getRoles().stream()
                    .flatMap(rol -> rol.getPermisos() != null ? rol.getPermisos().stream()
                            : java.util.stream.Stream.empty())
                    .map(p -> p.getNombre())
                    .distinct()
                    .collect(Collectors.toList()) : List.of();
            perfil.setPermisos(permisos);
        }

        return perfil;
    }

    // Método para vincular un deportista con un usuario existente
    @Transactional
    public void vincularDeportistaConUsuario(Integer deportistaId, Integer usuarioId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        Usuario usuario = userRepository.findById(usuarioId.longValue())
                .orElseThrow(() -> new RuntimeException("Usuario no encontrado con ID: " + usuarioId));

        // Validar que el usuario no esté ya vinculado a otra persona
        if (usuario.getPersona() != null) {
            throw new RuntimeException("El usuario " + usuario.getUsername() + " ya está vinculado a otra persona");
        }

        // Validar que el deportista no esté ya vinculado a otro usuario
        Usuario usuarioExistente = userRepository.findByPersona(deportista.getPersona()).orElse(null);
        if (usuarioExistente != null && !usuarioExistente.getId().equals(usuarioId)) {
            throw new RuntimeException("El deportista ya está vinculado al usuario " + usuarioExistente.getUsername());
        }

        // Vincular
        usuario.setPersona(deportista.getPersona());
        userRepository.save(usuario);
    }

    // Método para desvinculcar un deportista de su usuario
    // @Transactional: no es estrictamente necesario aquí (un solo save), pero se
    // deja para mantener consistencia y dejar espacio a futuras validaciones.
    @Transactional
    public void desvinculcarDeportistaDeUsuario(Integer deportistaId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        Usuario usuario = userRepository.findByPersona(deportista.getPersona())
                .orElseThrow(() -> new RuntimeException("El deportista no tiene un usuario vinculado"));

        // Desvinculcar
        usuario.setPersona(null);
        userRepository.save(usuario);
    }

    // Método para obtener el usuario vinculado a un deportista
    public Usuario obtenerUsuarioDeDeportista(Integer deportistaId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        return userRepository.findByPersona(deportista.getPersona())
                .orElseThrow(() -> new RuntimeException("El deportista no tiene un usuario vinculado"));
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

        java.util.Optional<Persona> persona = personaRepository.findByNumeroDocumento(numeroDocumento);
        if (persona.isPresent()) {
            return new ValidarDocumentoDTO(false, "El documento " + numeroDocumento + " ya está registrado");
        }

        return new ValidarDocumentoDTO(true, "El documento " + numeroDocumento + " está disponible");
    }

    // Validación en el registro de deportista
    private void validarDocumentoEnRegistro(String numeroDocumento) {
        if (numeroDocumento != null && !numeroDocumento.trim().isEmpty()) {
            java.util.Optional<Persona> persona = personaRepository.findByNumeroDocumento(numeroDocumento);
            if (persona.isPresent()) {
                throw new RuntimeException("El documento " + numeroDocumento + " ya está registrado en el sistema");
            }
        }
    }

    // Validación en la modificación de deportista
    private void validarDocumentoEnModificacion(Integer personaId, String numeroDocumento) {
        if (numeroDocumento != null && !numeroDocumento.trim().isEmpty()) {
            java.util.Optional<Persona> persona = personaRepository.findByNumeroDocumento(numeroDocumento);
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

    // Método para obtener el historial de cambios de estado de un deportista
    public List<HistorialDeportistaEstadoDTO> obtenerHistorialEstadoDeportista(Integer deportistaId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        List<HistorialDeportistaEstado> historial = historialDeportistaEstadoRepository
                .findByDeportistaIdOrderByFechaCambioDesc(deportistaId);

        return historial.stream().map(h -> {
            HistorialDeportistaEstadoDTO dto = new HistorialDeportistaEstadoDTO();
            dto.setId(h.getId());
            dto.setDeportistaId(h.getDeportista().getId());
            dto.setNombreDeportista(h.getDeportista().getPersona().getNombre());
            dto.setApellidosDeportista(h.getDeportista().getPersona().getApellidos());

            if (h.getEstadoAnterior() != null) {
                dto.setEstadoAnteriorId(h.getEstadoAnterior().getId());
                dto.setEstadoAnteriorNombre(h.getEstadoAnterior().getEstado());
            }

            dto.setEstadoNuevoId(h.getEstadoNuevo().getId());
            dto.setEstadoNuevoNombre(h.getEstadoNuevo().getEstado());
            dto.setFechaCambio(h.getFechaCambio());
            dto.setUsuarioId(h.getUsuarioId());

            if (h.getUsuarioId() != null) {
                java.util.Optional<Usuario> usuario = userRepository.findById(h.getUsuarioId().longValue());
                if (usuario.isPresent()) {
                    dto.setUsuarioUsername(usuario.get().getUsername());
                }
            }

            dto.setMotivoCambio(h.getMotivoCambio());
            return dto;
        }).collect(Collectors.toList());
    }

    // Método para obtener todo el historial de cambios de estado
    public List<HistorialDeportistaEstadoDTO> obtenerHistorialEstadoGlobal() {
        List<HistorialDeportistaEstado> historial = historialDeportistaEstadoRepository
                .findAllByOrderByFechaCambioDesc();

        return historial.stream().map(h -> {
            HistorialDeportistaEstadoDTO dto = new HistorialDeportistaEstadoDTO();
            dto.setId(h.getId());
            dto.setDeportistaId(h.getDeportista().getId());
            dto.setNombreDeportista(h.getDeportista().getPersona().getNombre());
            dto.setApellidosDeportista(h.getDeportista().getPersona().getApellidos());

            if (h.getEstadoAnterior() != null) {
                dto.setEstadoAnteriorId(h.getEstadoAnterior().getId());
                dto.setEstadoAnteriorNombre(h.getEstadoAnterior().getEstado());
            }

            dto.setEstadoNuevoId(h.getEstadoNuevo().getId());
            dto.setEstadoNuevoNombre(h.getEstadoNuevo().getEstado());
            dto.setFechaCambio(h.getFechaCambio());
            dto.setUsuarioId(h.getUsuarioId());

            if (h.getUsuarioId() != null) {
                java.util.Optional<Usuario> usuario = userRepository.findById(h.getUsuarioId().longValue());
                if (usuario.isPresent()) {
                    dto.setUsuarioUsername(usuario.get().getUsername());
                }
            }

            dto.setMotivoCambio(h.getMotivoCambio());
            return dto;
        }).collect(Collectors.toList());
    }

    // Método para guardar foto de perfil del deportista
    public UploadFotoDTO guardarFotoDeportista(Integer deportistaId, MultipartFile archivo) {
        try {
            Deportista deportista = deportistaRepository.findById(deportistaId)
                    .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

            String fotoAnterior = deportista.getFotoPerfil();

            // Guardar primero la nueva foto: si falla la validacion o el guardado, la foto anterior sigue intacta
            String rutaFoto = fileStorageService.guardarFoto(archivo, "deportistas");

            // Actualizar deportista con la ruta de la foto
            try {
                deportista.setFotoPerfil(rutaFoto);
                deportistaRepository.save(deportista);
            } catch (RuntimeException e) {
                // No quedo registrada: se descarta el archivo nuevo para no dejarlo huerfano
                try {
                    fileStorageService.eliminarFoto(rutaFoto);
                } catch (Exception ignorado) {
                    // el error original es el que importa
                }
                throw e;
            }

            // Solo cuando la nueva ya esta registrada se elimina la anterior
            if (fotoAnterior != null && !fotoAnterior.isEmpty()) {
                try {
                    fileStorageService.eliminarFoto(fotoAnterior);
                } catch (Exception e) {
                    // Log del error pero continuar: preferible un archivo huerfano a perder la foto vigente
                }
            }

            return new UploadFotoDTO(
                    true,
                    "Foto guardada exitosamente",
                    archivo.getOriginalFilename(),
                    "/api/deportistas/" + deportistaId + "/foto");
        } catch (Exception e) {
            return new UploadFotoDTO(
                    false,
                    "Error al guardar la foto: " + ErrorPublico.de(e),
                    null,
                    null);
        }
    }

    // Método para obtener la foto del deportista
    public byte[] obtenerFotoDeportista(Integer deportistaId) throws Exception {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        if (deportista.getFotoPerfil() == null || deportista.getFotoPerfil().isEmpty()) {
            throw new RuntimeException("El deportista no tiene foto de perfil");
        }

        return fileStorageService.descargarFoto(deportista.getFotoPerfil());
    }

    // Método para eliminar foto del deportista
    public void eliminarFotoDeportista(Integer deportistaId) throws Exception {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        if (deportista.getFotoPerfil() != null && !deportista.getFotoPerfil().isEmpty()) {
            fileStorageService.eliminarFoto(deportista.getFotoPerfil());
            deportista.setFotoPerfil(null);
            deportistaRepository.save(deportista);
        }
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

    // Método para registrar un entrenador
    // ==========================================
    // Este método recibe un DTO de Entrenador y lo convierte a una entidad
    // Entrenador
    // @Transactional: igual que registrarDeportista, son tres guardados ligados
    // (Persona + Entrenador + Usuario) que deben ser atómicos.
    @Transactional
    public Entrenador registrarEntrenador(EntrenadorDTO entrenadorDTO) {
        // Registrar la persona
        Persona persona = new Persona();
        persona.setNombre(entrenadorDTO.getNombre());
        persona.setApellidos(entrenadorDTO.getApellidos());
        persona.setDireccion(entrenadorDTO.getDireccion());
        persona.setTelefono(entrenadorDTO.getTelefono());
        persona.setFechaNacimiento(entrenadorDTO.getFechaNacimiento());
        referencias.exigirGenero(entrenadorDTO.getGeneroId());
        persona.setGeneroId(entrenadorDTO.getGeneroId());
        Persona personaGuardada = personaRepository.save(persona);

        // Registrar el entrenador
        Entrenador entrenador = new Entrenador();
        entrenador.setPersona(personaGuardada);
        entrenador.setFechaContratacion(entrenadorDTO.getFechaContratacion());
        entrenador.setFechaContratacion(entrenadorDTO.getFechaContratacion());
        entrenador.setEspecializacion(entrenadorDTO.getEspecializacion());
        // entrenador.setEstadoId(entrenadorDTO.getEstadoId());
        // Setear el estado usando la relación
        EstadoPersona estado = estadoPersonaRepository.findById(entrenadorDTO.getEstadoId())
                .orElseThrow(() -> new RuntimeException("Estado no encontrado"));
        entrenador.setEstado(estado);
        Entrenador entrenadorGuardado = entrenadorRepository.save(entrenador);

        // Registrar al entrenador como usuario
        String username = generarUsername(
                entrenadorDTO.getNombre(),
                entrenadorDTO.getApellidos());
        String email = username + "@cheermanager.com"; // Generar un email ficticio o usar uno proporcionado
        String password = ClaveTemporal.generar(); // aleatoria; el admin entrega una temporal con /clave-temporal
        Rol rolEntrenador = rolRepository.findByNombre("Entrenador")
                .orElseThrow(() -> new RuntimeException("El rol 'Entrenador' no existe en la base de datos"));

        // Antes se calculaban username/email/password/rol pero NUNCA se creaba el
        // usuario:
        // el entrenador quedaba sin acceso al sistema.
        registrarUsuario(personaGuardada, username, email, password, rolEntrenador.getId(), true);

        return entrenadorGuardado;
    }

    // Método para modificar un entrenador
    // @Transactional: actualiza Persona y Entrenador en el mismo flujo.
    @Transactional
    public Entrenador modificarEntrenador(Integer id, EntrenadorDTO dto) {

        return entrenadorRepository.findById(id).map(entrenador -> {

            Persona persona = entrenador.getPersona();

            if (dto.getNombre() != null && !dto.getNombre().isBlank()) {
                persona.setNombre(dto.getNombre());
            }

            if (dto.getApellidos() != null && !dto.getApellidos().isBlank()) {
                persona.setApellidos(dto.getApellidos());
            }

            if (dto.getDireccion() != null) {
                persona.setDireccion(dto.getDireccion());
            }

            if (dto.getTelefono() != null) {
                persona.setTelefono(dto.getTelefono());
            }

            if (dto.getFechaNacimiento() != null) {
                persona.setFechaNacimiento(dto.getFechaNacimiento());
            }

            if (dto.getGeneroId() != null) {
                referencias.exigirGenero(dto.getGeneroId());
                persona.setGeneroId(dto.getGeneroId());
            }

            personaRepository.save(persona);

            if (dto.getFechaContratacion() != null) {
                entrenador.setFechaContratacion(dto.getFechaContratacion());
            }

            if (dto.getEspecializacion() != null) {
                entrenador.setEspecializacion(dto.getEspecializacion());
            }

            if (dto.getEstadoId() != null) {
                EstadoPersona estado = estadoPersonaRepository.findById(dto.getEstadoId())
                        .orElseThrow(() -> new RuntimeException("Estado no encontrado"));
                entrenador.setEstado(estado);
            }

            return entrenadorRepository.save(entrenador);
        }).orElseThrow(() -> new RuntimeException("Entrenador no encontrado"));
    }

    // Método para listar todos los entrenadores
    public List<Entrenador> listarEntrenadores() {
        return entrenadorRepository.findAll();
    }

    // Método para eliminar un entrenador
    // @Transactional: cambia estado de Entrenador + desactiva su Usuario.
    @Transactional
    public void eliminarEntrenador(Integer id) {
        Entrenador entrenador = entrenadorRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Entrenador no encontrado"));

        entrenador.setEstado(estadoRetirado());
        entrenadorRepository.save(entrenador);

        // Desactivar usuario (si lo tiene)
        userRepository.findByPersona(entrenador.getPersona()).ifPresent(usuario -> {
            usuario.setActivo(false);
            userRepository.save(usuario);
            AutorizacionCache.olvidarUsuario(usuario.getId());
        });
    }

}
