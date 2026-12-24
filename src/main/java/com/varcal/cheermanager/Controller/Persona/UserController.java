package com.varcal.cheermanager.Controller.Persona;

import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.DTO.Comunes.Crear;
import com.varcal.cheermanager.Tenant.ReferenciasClub;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

import com.varcal.cheermanager.Utils.SinPermisoEspecifico;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.DTO.Ath.RolConConteoDTO;
import com.varcal.cheermanager.DTO.Ath.UsuarioDTO;
import com.varcal.cheermanager.DTO.Persona.ActualizarPerfilDTO;
import com.varcal.cheermanager.DTO.Persona.PersonaDTO;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Genero;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Service.Auth.AuthService;
import com.varcal.cheermanager.Service.Auth.RolService;
import com.varcal.cheermanager.Service.Auth.UsuarioService;
import com.varcal.cheermanager.Service.Persona.GeneroService;
import com.varcal.cheermanager.Service.Persona.PersonaService;
import com.varcal.cheermanager.Service.Persona.CuentaAccesoService;
import com.varcal.cheermanager.Utils.RequiresPermission;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.security.AutorizacionCache;

@RestController
@RequestMapping("/api/usuario")
public class UserController {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ReferenciasClub referencias;

    @Autowired
    private TenantLookupRepository tenantLookup;
    @Autowired
    private PersonaService personaService;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private RolRepository rolRepository;

    @Autowired
    private PersonaRepository personaRepository;

    @Autowired
    private GeneroService generoService;

    @Autowired
    private RolService rolService;

    @Autowired
    private CuentaAccesoService cuentaService;

    @Autowired
    private com.varcal.cheermanager.Service.Auth.JerarquiaAccesoService jerarquia;

    /** Respuesta uniforme para las negativas del techo de permisos (403) y del ultimo administrador (409). */
    private static ResponseEntity<?> negado(org.springframework.web.server.ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(java.util.Map.of("success", false, "message", e.getReason()));
    }

    @PostMapping("/registrar")
    @RequiresPermission("crear_usuario")
    public ResponseEntity<?> registrarUsuario(@Validated(Crear.class) @RequestBody UsuarioDTO usuarioDTO) {
        try {
            // Nadie crea una cuenta con un rol que tenga mas permisos que el suyo propio.
            if (usuarioDTO.getRolId() != null) {
                rolRepository.findById(usuarioDTO.getRolId())
                        .ifPresent(rol -> jerarquia.exigirPuedeOtorgarRoles(List.of(rol)));
            }

            Persona persona = null;
            Persona nueva = null;

            // Caso: persona existente
            if (usuarioDTO.getPersonaId() != null) {
                persona = personaRepository.findById(usuarioDTO.getPersonaId())
                        .orElseThrow(() -> new RuntimeException(
                                "Persona no encontrada con el ID: " + usuarioDTO.getPersonaId()));
            }

            // Caso: datos de persona nueva explícitamente enviados
            else if (usuarioDTO.getNombre() != null && usuarioDTO.getApellidos() != null) {
                nueva = new Persona();
                persona = nueva;
                persona.setNombre(usuarioDTO.getNombre());
                persona.setApellidos(usuarioDTO.getApellidos());
                persona.setDireccion(usuarioDTO.getDireccion());
                persona.setTelefono(usuarioDTO.getTelefono());
                persona.setFechaNacimiento(usuarioDTO.getFechaNacimiento());
                referencias.exigirGenero(usuarioDTO.getGeneroId());
                persona.setGeneroId(usuarioDTO.getGeneroId());
            }

            // Si no hay persona, el valor queda en null — se permite
            // Registrar el usuario. La clave la conoce quien la escribe: su duenno debe cambiarla al ingresar.
            // Con persona nueva, persona y usuario se guardan juntos (si el usuario falla, no queda la persona sola).
            Usuario usuario = nueva != null
                    ? cuentaService.registrarUsuarioConPersonaNueva(
                            nueva, usuarioDTO.getUsername(), usuarioDTO.getEmail(), usuarioDTO.getPassword(),
                            usuarioDTO.getRolId(), true)
                    : cuentaService.registrarUsuario(
                            persona,
                            usuarioDTO.getUsername(),
                            usuarioDTO.getEmail(),
                            usuarioDTO.getPassword(),
                            usuarioDTO.getRolId(),
                            true);

            return ResponseEntity.ok(new UsuarioDTO(usuario)); // DTO: nunca la entidad (filtraba el hash)
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return negado(e);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al registrar el usuario: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}")
    @RequiresPermission("ver_usuario")
    public ResponseEntity<?> obtenerUsuarioPorId(@PathVariable Integer id) {
        try {
            Usuario usuario = userRepository.findById(id.longValue())
                    .orElseThrow(() -> new RuntimeException("Usuario no encontrado con el ID: " + id));
            return ResponseEntity.ok(new UsuarioDTO(usuario)); // Mapear al DTO
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener el usuario: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/listar")
    @RequiresPermission("ver_usuarios")
    public ResponseEntity<?> listarUsuarios(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean incluirInactivos) {
        try {
            List<Usuario> base = new java.util.ArrayList<>(userRepository.findAll());
            if (incluirInactivos) {
                // El @SQLRestriction oculta los desactivados: se piden aparte (consulta nativa filtrada por club).
                base.addAll(userRepository.findInactivosDelClub(com.varcal.cheermanager.Tenant.TenantContext.require()));
                base.sort(java.util.Comparator.comparing(Usuario::getId));
            }
            List<UsuarioDTO> usuarios = base.stream()
                    .map(UsuarioDTO::new) // Mapear cada usuario al DTO
                    .collect(Collectors.toList());
            return ResponseEntity.ok(usuarios);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al listar los usuarios: " + ErrorPublico.de(e));
        }
    }

    @PutMapping("/actualizar/{id}")
    @RequiresPermission("modificar_usuario")
    public ResponseEntity<?> actualizarUsuario(@PathVariable Integer id, @Valid @RequestBody UsuarioDTO usuarioDTO) {
        // La clave es opcional al editar (vacia = no cambiar); si viene, cumple la misma regla que el cambio de clave.
        String claveNueva = usuarioDTO.getPassword();
        if (claveNueva != null && !claveNueva.isEmpty()) {
            if (claveNueva.length() < 8) {
                return ResponseEntity.badRequest().body("La contrasena debe tener al menos 8 caracteres");
            }
            if (claveNueva.length() > 72) {
                return ResponseEntity.badRequest().body("La contrasena no puede superar 72 caracteres");
            }
        }
        try {
            Usuario usuario = userRepository.findById(id.longValue())
                    .orElseThrow(() -> new RuntimeException("Usuario no encontrado con el ID: " + id));

            // Techo de permisos: cambiar datos, clave o rol de alguien exige tener todo lo que ese usuario puede hacer
            // (si no, bastaria "modificar_usuario" para ponerle una clave nueva al Administrador y entrar como el).
            jerarquia.exigirPuedeGestionar(usuario);

            // Correo y clave de la PROPIA cuenta se cambian en "Mi perfil" / "Cambiar contraseña", donde piden la clave actual.
            // (Con soporte la cuenta propia no cuenta como propia: ver esLaCuentaPropia; sus cambios quedan en la auditoria.)
            if (esLaCuentaPropia(id)) {
                boolean cambiaCorreo = usuarioDTO.getEmail() != null && !usuarioDTO.getEmail().equalsIgnoreCase(usuario.getEmail());
                boolean cambiaClave = usuarioDTO.getPassword() != null && !usuarioDTO.getPassword().isEmpty();
                if (cambiaCorreo || cambiaClave) {
                    return ResponseEntity.status(403).body("Tu correo y tu contraseña se cambian desde tu perfil, pidiendo la contraseña actual");
                }
            }
            // Actualizar los datos del usuario
            usuario.setUsername(usuarioDTO.getUsername());
            usuario.setEmail(usuarioDTO.getEmail());
            if (usuarioDTO.getPassword() != null && !usuarioDTO.getPassword().isEmpty()) {
                usuario.setPasswordHash(BCrypt.hashpw(usuarioDTO.getPassword(), BCrypt.gensalt())); // Hashear la nueva
                                                                                                    // contraseña
                // Si la pone otra persona, el duenno de la cuenta debe cambiarla (cambiar la propia no obliga).
                if (!esLaCuentaPropia(id)) {
                    usuario.setRequiereCambioPassword(true);
                    usuario.cerrarSesiones();
                }
            }
            if (usuarioDTO.getRolId() != null) {
                Rol rol = rolRepository.findById(usuarioDTO.getRolId())
                        .orElseThrow(() -> new RuntimeException(
                                "El rol con ID '" + usuarioDTO.getRolId() + "' no existe en la base de datos"));
                boolean cambia = usuario.getRol() == null || !usuario.getRol().getId().equals(rol.getId());
                if (cambia) {
                    jerarquia.exigirNoEsUnoMismo(id, "cambiar el rol de");
                    jerarquia.exigirPuedeOtorgarRoles(List.of(rol));
                    if (!com.varcal.cheermanager.Service.Auth.JerarquiaAccesoService.ROL_ADMINISTRADOR
                            .equalsIgnoreCase(rol.getNombre())) {
                        jerarquia.exigirNoDejarSinAdministrador(usuario, "quitarle el rol");
                    }
                }
                usuario.setRol(rol);
            }
            // El DTO ya traía este campo, pero nunca se aplicaba — por eso
            // "Activar/Desactivar" en el front no tenía forma de funcionar
            // contra este endpoint.
            if (usuarioDTO.getActivo() != null) {
                if (!usuarioDTO.getActivo()) {
                    jerarquia.exigirNoEsUnoMismo(id, "desactivar");
                    jerarquia.exigirNoDejarSinAdministrador(usuario, "desactivar");
                }
                usuario.setActivo(usuarioDTO.getActivo());
            }

            Usuario usuarioActualizado = userRepository.save(usuario);
            AutorizacionCache.olvidarUsuario(id);   // cambio de rol o de activo/inactivo: debe notarse YA
            return ResponseEntity.ok(new UsuarioDTO(usuarioActualizado)); // Devolver el usuario actualizado
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return negado(e);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al actualizar el usuario: " + ErrorPublico.de(e));
        }
    }

    /** Reactiva un usuario desactivado (el PUT /actualizar no lo encuentra: el @SQLRestriction lo oculta). */
    @org.springframework.web.bind.annotation.PostMapping("/{id}/reactivar")
    @RequiresPermission("modificar_usuario")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> reactivarUsuario(@PathVariable Integer id) {
        int n = userRepository.reactivarPorId(id.longValue(), com.varcal.cheermanager.Tenant.TenantContext.require());
        if (n == 0) {
            return ResponseEntity.status(404).body("No hay un usuario desactivado con ese ID en tu club");
        }
        return ResponseEntity.ok("Usuario reactivado");
    }

    @DeleteMapping("/eliminar/{id}")
    @RequiresPermission("eliminar_usuario")
    public ResponseEntity<?> eliminarUsuario(@PathVariable Integer id) {
        try {
            Usuario objetivo = userRepository.findById(id.longValue()).orElse(null);
            if (objetivo == null) {
                return ResponseEntity.status(404).body("Usuario no encontrado con el ID: " + id);
            }
            jerarquia.exigirNoEsUnoMismo(id, "eliminar");
            jerarquia.exigirPuedeGestionar(objetivo);
            jerarquia.exigirNoDejarSinAdministrador(objetivo, "eliminar");
            userRepository.deleteById(id.longValue());
            AutorizacionCache.olvidarUsuario(id);
            return ResponseEntity.ok("Usuario eliminado exitosamente");
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return negado(e);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al eliminar el usuario: " + ErrorPublico.de(e));
        }
    }

    // metodos para permisos ==========================

    @GetMapping("/permisos")
    @SinPermisoEspecifico("permisos del propio usuario")
    public ResponseEntity<?> getPermisos() {
        Integer userId = getAuthenticatedUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body("Usuario no autenticado");
        }

        try {
            Set<String> permisos = authService.getPermisosUsuario(userId);
            return ResponseEntity.ok(permisos);
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        }
    }

    @GetMapping("/me")
    @SinPermisoEspecifico("perfil propio")
    public ResponseEntity<?> getCurrentUser() {
        Integer userId = getAuthenticatedUserId();

        if (userId == null) {
            return ResponseEntity.status(401).body("No hay usuario autenticado");
        }

        return userRepository.findById((long) userId)
                .map(user -> ResponseEntity.ok(new UsuarioDTO(user)))
                .orElseGet(() -> ResponseEntity.status(404).body(null));
    }

    // Auto-servicio: el propio usuario autenticado edita SU perfil (no requiere
    // el permiso administrativo "modificar_usuario", que sigue reservado para
    // que un admin edite a cualquier otro usuario vía PUT /actualizar/{id}).
    // Solo se tocan: email (con validación de unicidad) y los datos de la
    // Persona asociada (nombre, direccion, telefono, fechaNacimiento, generoId).
    // Deliberadamente NO permite cambiar username, rol ni password (eso ya
    // tiene su propio endpoint: POST /api/change-password).
    @PutMapping("/me")
    @SinPermisoEspecifico("perfil propio")
    public ResponseEntity<?> actualizarMiPerfil(@Valid @RequestBody ActualizarPerfilDTO dto) {
        Integer userId = getAuthenticatedUserId();
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "No hay usuario autenticado"));
        }

        Usuario usuario = userRepository.findById(userId.longValue()).orElse(null);
        if (usuario == null) {
            return ResponseEntity.status(404).body(Map.of("success", false, "message", "Usuario no encontrado"));
        }

        if (usuario.getPersona() == null) {
            return ResponseEntity.status(400).body(Map.of(
                    "success", false,
                    "message", "Tu usuario no tiene una persona asociada. Contacta a un administrador para vincular tus datos."
            ));
        }

        if (dto.getNombre() == null || dto.getNombre().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "El nombre es requerido"));
        }

        // Email: solo se valida/actualiza si viene y es distinto al actual.
        if (dto.getEmail() != null && !dto.getEmail().isBlank() && !dto.getEmail().equalsIgnoreCase(usuario.getEmail())) {
            // El correo sirve para recuperar la cuenta: quien tenga solo la sesion abierta no puede cambiarlo sin la clave.
            if (dto.getPasswordActual() == null || dto.getPasswordActual().isEmpty()
                    || !claveCoincide(dto.getPasswordActual(), usuario.getPasswordHash())) {
                return ResponseEntity.status(403).body(Map.of("success", false, "code", "CLAVE_ACTUAL_REQUERIDA",
                        "message", "Para cambiar tu correo escribe tu contraseña actual"));
            }
            if (tenantLookup.emailExisteEnAlgunClub(dto.getEmail())) {
                return ResponseEntity.status(409).body(Map.of("success", false, "message", "Ese email ya está en uso por otro usuario"));
            }
            usuario.setEmail(dto.getEmail());
        }

        try {
            PersonaDTO personaDTO = new PersonaDTO();
            personaDTO.setNombre(dto.getNombre());
            personaDTO.setDireccion(dto.getDireccion());
            personaDTO.setTelefono(dto.getTelefono());
            personaDTO.setFechaNacimiento(dto.getFechaNacimiento());
            personaDTO.setGeneroId(dto.getGeneroId());

            personaService.modificarPersona(usuario.getPersona().getId(), personaDTO);
            Usuario usuarioActualizado = userRepository.save(usuario);

            return ResponseEntity.ok(new UsuarioDTO(usuarioActualizado));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "message", "Error al actualizar el perfil: " + ErrorPublico.de(e)));
        }
    }

    private Integer getAuthenticatedUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }

        Object details = authentication.getDetails();
        if (details instanceof Map<?, ?> detailMap) {
            Object userId = detailMap.get("userId");
            if (userId instanceof Number) {
                return ((Number) userId).intValue();
            }
        }

        return null;
    }

    /** true si la cuenta es la de quien hace la peticion. En una sesion de soporte nunca lo es. */
    private static boolean claveCoincide(String clave, String hash) {
        try {
            return BCrypt.checkpw(clave, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean esLaCuentaPropia(Integer usuarioId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean soporte = authentication != null && authentication.getDetails() instanceof Map<?, ?> detalles
                && Boolean.TRUE.equals(detalles.get("soporte"));
        return !soporte && usuarioId.equals(getAuthenticatedUserId());
    }

    @GetMapping("/genero/listar")
    @SinPermisoEspecifico("catalogo de lectura")
    public ResponseEntity<List<Genero>> listarGeneros() {
        return ResponseEntity.ok(generoService.listar());
    }

    @GetMapping("/rol/listar")
    @RequiresPermission("ver_roles")
    public ResponseEntity<List<Rol>> listarRoles() {
        return ResponseEntity.ok(rolService.listar());
    }

    @GetMapping("/rol/listar-con-usuarios")
    @RequiresPermission("ver_roles")
    public ResponseEntity<List<RolConConteoDTO>> listarConUsuarios() {
        return ResponseEntity.ok(rolService.listarRolesConConteo());
    }

    // Métodos para multi-rol support
    @PostMapping("/{usuarioId}/asignar-roles")
    @RequiresPermission("asignar_permiso")
    public ResponseEntity<?> asignarRoles(@PathVariable Integer usuarioId, @RequestBody Set<Integer> rolIds) {
        try {
            Usuario objetivo = userRepository.findById(usuarioId.longValue()).orElse(null);
            if (objetivo == null) {
                return ResponseEntity.status(404).body("Usuario no encontrado");
            }
            List<Rol> nuevos = rolRepository.findAllById(rolIds);
            jerarquia.exigirNoEsUnoMismo(usuarioId, "cambiar los roles de");
            jerarquia.exigirPuedeGestionar(objetivo);
            jerarquia.exigirPuedeOtorgarRoles(nuevos);
            if (nuevos.stream().noneMatch(r -> com.varcal.cheermanager.Service.Auth.JerarquiaAccesoService.ROL_ADMINISTRADOR
                    .equalsIgnoreCase(r.getNombre()))) {
                jerarquia.exigirNoDejarSinAdministrador(objetivo, "quitarle el rol");
            }
            Usuario usuarioActualizado = usuarioService.asignarRoles(usuarioId, rolIds);
            if (usuarioActualizado == null) {
                return ResponseEntity.status(404).body("Usuario no encontrado");
            }
            return ResponseEntity.ok(new UsuarioDTO(usuarioActualizado));
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return negado(e);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al asignar roles: " + ErrorPublico.de(e));
        }
    }

    /** Genera una clave temporal (se muestra una sola vez). Reemplaza la antigua clave por defecto "0000". */
    @PostMapping("/{usuarioId}/clave-temporal")
    @RequiresPermission("restablecer_clave_usuario")
    public ResponseEntity<?> claveTemporal(@PathVariable Integer usuarioId) {
        // La clave temporal deja la sesion obligada a cambiarla: pedida para si mismo, puede perderse antes de leerla
        // y dejar la cuenta sin acceso. La propia se cambia sabiendo la actual.
        if (esLaCuentaPropia(usuarioId)) {
            return ResponseEntity.badRequest().body(java.util.Map.of("success", false, "message",
                    "No puedes generarte una clave temporal. Cambia tu contraseña en /cambiar-password."));
        }
        // Techo de permisos: restablecer la clave de alguien es entrar como el, asi que exige tener todo lo suyo.
        Usuario objetivo = userRepository.findById(usuarioId.longValue()).orElse(null);
        if (objetivo != null) {
            try {
                jerarquia.exigirPuedeGestionar(objetivo);
            } catch (org.springframework.web.server.ResponseStatusException e) {
                return negado(e);
            }
        }
        String clave = cuentaService.restablecerClaveTemporal(usuarioId.longValue());
        return ResponseEntity.ok(java.util.Map.of("claveTemporal", clave,
                "aviso", "Entregala por un canal privado. Debera cambiarla al ingresar."));
    }

    @GetMapping("/{usuarioId}/roles")
    @RequiresPermission("ver_usuario")
    public ResponseEntity<?> obtenerRolesUsuario(@PathVariable Integer usuarioId) {
        try {
            Set<Rol> roles = usuarioService.obtenerRoles(usuarioId);
            if (roles.isEmpty()) {
                return ResponseEntity.status(404).body("Usuario sin roles asignados");
            }
            return ResponseEntity.ok(roles);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener roles: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{usuarioId}/permisos-todos")
    @RequiresPermission("ver_usuario")
    public ResponseEntity<?> obtenerPermisosUsuario(@PathVariable Integer usuarioId) {
        try {
            Set<String> permisos = usuarioService.obtenerPermisos(usuarioId);
            if (permisos.isEmpty()) {
                return ResponseEntity.status(404).body("Usuario sin permisos asignados");
            }
            return ResponseEntity.ok(permisos);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener permisos: " + ErrorPublico.de(e));
        }
    }

}