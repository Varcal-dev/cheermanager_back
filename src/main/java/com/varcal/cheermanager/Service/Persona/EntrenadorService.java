package com.varcal.cheermanager.Service.Persona;

import com.varcal.cheermanager.DTO.Persona.EntrenadorDTO;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Tenant.ReferenciasClub;
import com.varcal.cheermanager.Utils.ClaveTemporal;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.security.AutorizacionCache;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Alta, modificacion, listado y retiro de entrenadores. (Antes vivia en PersonaService.) */
@Service
public class EntrenadorService {

    @Autowired
    private PersonaService personaService;

    @Autowired
    private CuentaAccesoService cuentaService;

    @Autowired
    private PersonaRepository personaRepository;

    @Autowired
    private EntrenadorRepository entrenadorRepository;

    @Autowired
    private EstadoPersonaRepository estadoPersonaRepository;

    @Autowired
    private RolRepository rolRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ReferenciasClub referencias;

    @Autowired(required = false)
    private com.varcal.cheermanager.repository.Org_dep.GrupoEntrenadorRepository asignaciones;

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
        String username = cuentaService.generarUsername(
                entrenadorDTO.getNombre(),
                entrenadorDTO.getApellidos());
        String email = username + "@cheermanager.com"; // Generar un email ficticio o usar uno proporcionado
        String password = ClaveTemporal.generar(); // aleatoria; el admin entrega una temporal con /clave-temporal
        Rol rolEntrenador = rolRepository.findByNombre("Entrenador")
                .orElseThrow(() -> new RuntimeException("El rol 'Entrenador' no existe en la base de datos"));

        // Antes se calculaban username/email/password/rol pero NUNCA se creaba el
        // usuario:
        // el entrenador quedaba sin acceso al sistema.
        cuentaService.registrarUsuario(personaGuardada, username, email, password, rolEntrenador.getId(), true);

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

        entrenador.setEstado(personaService.estadoRetirado());
        entrenadorRepository.save(entrenador);

        // Un entrenador retirado no sigue en los grupos: se cierran sus asignaciones abiertas (horario y horas).
        if (asignaciones != null) {
            java.time.LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
            for (var a : asignaciones.findByEntrenadorIdOrderByFechaInicioDesc(id)) {
                if (a.getFechaFin() == null) {
                    a.setFechaFin(hoy);
                    asignaciones.save(a);
                }
            }
        }

        // Desactivar usuario (si lo tiene)
        userRepository.findByPersona(entrenador.getPersona()).ifPresent(usuario -> {
            usuario.setActivo(false);
            userRepository.save(usuario);
            AutorizacionCache.olvidarUsuario(usuario.getId());
        });
    }
}
