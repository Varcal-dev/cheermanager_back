package com.varcal.cheermanager.Service.Persona;

import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;
import com.varcal.cheermanager.Utils.ClaveTemporal;
import com.varcal.cheermanager.Utils.UsernameUtils;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cuentas de acceso: nombre de usuario, alta de usuarios, clave temporal y vinculo usuario-deportista.
 * (Antes vivia en PersonaService.)
 */
@Service
public class CuentaAccesoService {

    @Autowired
    private TenantLookupRepository tenantLookup;

    @Autowired
    private RolRepository rolRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DeportistaRepository deportistaRepository;

        public String generarUsername(String nombre, String apellidos) {

        String primerNombre = UsernameUtils.primerToken(nombre);
        String primerApellido = UsernameUtils.primerToken(apellidos);

        String base = UsernameUtils.normalizar(primerNombre)
                + "." + UsernameUtils.normalizar(primerApellido);

        // El conteo da el primer candidato, pero no es una garantia: tras anonimizar o borrar usuarios puede caer en un
        // numero ya usado. Se avanza hasta uno libre (username y correo derivado, ambos unicos entre clubes).
        long n = tenantLookup.contarUsernamesConPrefijo(base) + 1; // global: el username es unico entre clubes
        for (int intento = 0; intento < 10_000; intento++, n++) {
            String candidato = base + "_" + n;
            if (!tenantLookup.usernameExisteEnAlgunClub(candidato)
                    && !tenantLookup.emailExisteEnAlgunClub(candidato + "@cheermanager.com")) {
                return candidato;
            }
        }
        throw new IllegalStateException("No se pudo generar un nombre de usuario libre para " + base);
    }

    @Autowired
    private com.varcal.cheermanager.repository.Personas.PersonaRepository personaRepository;

    /**
     * Alta de usuario con una persona NUEVA: la persona y el usuario se guardan en la misma transaccion, asi un
     * username o correo repetido, un rol inexistente o cualquier otro fallo no deja la persona huerfana.
     */
    @Transactional
    public Usuario registrarUsuarioConPersonaNueva(Persona personaSinGuardar, String username, String email,
            String password, Integer rolId, boolean requiereCambioPassword) {
        if (tenantLookup.usernameExisteEnAlgunClub(username)) {
            throw new RuntimeException("El nombre de usuario ya está en uso");
        }
        if (tenantLookup.emailExisteEnAlgunClub(email)) {
            throw new RuntimeException("El correo electrónico ya está en uso");
        }
        Persona persona = personaRepository.save(personaSinGuardar);
        return registrarUsuario(persona, username, email, password, rolId, requiereCambioPassword);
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

        // Una persona, un usuario.
        if (persona != null && persona.getId() != null && userRepository.findByPersona(persona).isPresent()) {
            throw new RuntimeException("Esa persona ya tiene un usuario");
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
        u.cerrarSesiones();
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
}
