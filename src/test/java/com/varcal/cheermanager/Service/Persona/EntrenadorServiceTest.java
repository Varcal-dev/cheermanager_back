package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Persona.EntrenadorDTO;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Tenant.ReferenciasClub;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Entrenadores: alta con usuario, modificacion parcial y retiro (que desactiva su usuario). */
class EntrenadorServiceTest {

    PersonaService personas;
    CuentaAccesoService usuarios;
    PersonaRepository personaRepo;
    EntrenadorRepository entrenadorRepo;
    EstadoPersonaRepository estadoRepo;
    RolRepository rolRepo;
    UserRepository userRepo;
    EntrenadorService servicio;

    @BeforeEach
    void setUp() {
        personas = mock(PersonaService.class);
        usuarios = mock(CuentaAccesoService.class);
        personaRepo = mock(PersonaRepository.class);
        entrenadorRepo = mock(EntrenadorRepository.class);
        estadoRepo = mock(EstadoPersonaRepository.class);
        rolRepo = mock(RolRepository.class);
        userRepo = mock(UserRepository.class);
        servicio = new EntrenadorService();
        Fakes.inyectar(servicio, "personaService", personas);
        Fakes.inyectar(servicio, "cuentaService", usuarios);
        Fakes.inyectar(servicio, "personaRepository", personaRepo);
        Fakes.inyectar(servicio, "entrenadorRepository", entrenadorRepo);
        Fakes.inyectar(servicio, "estadoPersonaRepository", estadoRepo);
        Fakes.inyectar(servicio, "rolRepository", rolRepo);
        Fakes.inyectar(servicio, "userRepository", userRepo);
        Fakes.inyectar(servicio, "referencias", mock(ReferenciasClub.class));
        when(personaRepo.save(any(Persona.class))).thenAnswer(i -> i.getArgument(0));
        when(entrenadorRepo.save(any(Entrenador.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void registrarCreaPersonaEntrenadorYUsuarioConElRolEntrenador() {
        EstadoPersona activo = new EstadoPersona();
        Rol rol = new Rol();
        rol.setId(9);
        when(estadoRepo.findById(1)).thenReturn(Optional.of(activo));
        when(rolRepo.findByNombre("Entrenador")).thenReturn(Optional.of(rol));
        when(usuarios.generarUsername("Ana", "Perez")).thenReturn("ana.perez");
        EntrenadorDTO dto = new EntrenadorDTO();
        dto.setNombre("Ana");
        dto.setApellidos("Perez");
        dto.setEstadoId(1);
        dto.setGeneroId(1);

        Entrenador e = servicio.registrarEntrenador(dto);

        assertSame(activo, e.getEstado());
        assertEquals("Ana", e.getPersona().getNombre());
        verify(usuarios).registrarUsuario(eq(e.getPersona()), eq("ana.perez"), eq("ana.perez@cheermanager.com"),
                anyString(), eq(9), eq(true));
    }

    @Test
    void sinElRolEntrenadorElAltaFalla() {
        when(estadoRepo.findById(anyInt())).thenReturn(Optional.of(new EstadoPersona()));
        when(rolRepo.findByNombre("Entrenador")).thenReturn(Optional.empty());
        EntrenadorDTO dto = new EntrenadorDTO();
        dto.setNombre("Ana");
        dto.setApellidos("Perez");
        dto.setEstadoId(1);

        assertThrows(RuntimeException.class, () -> servicio.registrarEntrenador(dto));
        verify(usuarios, never()).registrarUsuario(any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void modificarSoloCambiaLoQueLlega() {
        Persona persona = new Persona();
        persona.setNombre("Ana");
        persona.setApellidos("Perez");
        persona.setTelefono("300");
        Entrenador entrenador = new Entrenador();
        entrenador.setPersona(persona);
        entrenador.setEspecializacion("Stunts");
        when(entrenadorRepo.findById(4)).thenReturn(Optional.of(entrenador));
        EntrenadorDTO dto = new EntrenadorDTO();
        dto.setNombre("  ");            // en blanco: se ignora
        dto.setTelefono("311");

        Entrenador r = servicio.modificarEntrenador(4, dto);

        assertEquals("Ana", r.getPersona().getNombre());
        assertEquals("311", r.getPersona().getTelefono());
        assertEquals("Stunts", r.getEspecializacion());
    }

    @Test
    void modificarUnEntrenadorInexistenteFalla() {
        when(entrenadorRepo.findById(99)).thenReturn(Optional.empty());
        assertThrows(RuntimeException.class, () -> servicio.modificarEntrenador(99, new EntrenadorDTO()));
    }

    @Test
    void eliminarRetiraAlEntrenadorYDesactivaSuUsuario() {
        Persona persona = new Persona();
        Entrenador entrenador = new Entrenador();
        entrenador.setPersona(persona);
        EstadoPersona retirado = new EstadoPersona();
        Usuario usuario = new Usuario();
        usuario.setId(5);
        usuario.setActivo(true);
        when(entrenadorRepo.findById(4)).thenReturn(Optional.of(entrenador));
        when(personas.estadoRetirado()).thenReturn(retirado);
        when(userRepo.findByPersona(persona)).thenReturn(Optional.of(usuario));

        servicio.eliminarEntrenador(4);

        assertSame(retirado, entrenador.getEstado());
        assertFalse(usuario.getActivo());
        verify(userRepo).save(usuario);
    }

    @Test
    void eliminarSinUsuarioSoloRetira() {
        Persona persona = new Persona();
        Entrenador entrenador = new Entrenador();
        entrenador.setPersona(persona);
        when(entrenadorRepo.findById(4)).thenReturn(Optional.of(entrenador));
        when(personas.estadoRetirado()).thenReturn(new EstadoPersona());
        when(userRepo.findByPersona(persona)).thenReturn(Optional.empty());

        servicio.eliminarEntrenador(4);

        verify(entrenadorRepo).save(entrenador);
        verify(userRepo, never()).save(any());
    }

    @Test
    void retirarCierraLasAsignacionesAbiertasDelEntrenador() {
        var asig = mock(com.varcal.cheermanager.repository.Org_dep.GrupoEntrenadorRepository.class);
        Fakes.inyectar(servicio, "asignaciones", asig);
        Persona persona = new Persona();
        Entrenador entrenador = new Entrenador();
        entrenador.setPersona(persona);
        when(entrenadorRepo.findById(4)).thenReturn(Optional.of(entrenador));
        when(personas.estadoRetirado()).thenReturn(new EstadoPersona());
        when(userRepo.findByPersona(persona)).thenReturn(Optional.empty());
        var abierta = new com.varcal.cheermanager.Models.Org_dep.GrupoEntrenador();
        var cerrada = new com.varcal.cheermanager.Models.Org_dep.GrupoEntrenador();
        cerrada.setFechaFin(java.time.LocalDate.of(2026, 1, 1));
        when(asig.findByEntrenadorIdOrderByFechaInicioDesc(4)).thenReturn(java.util.List.of(abierta, cerrada));

        servicio.eliminarEntrenador(4);

        assertNotNull(abierta.getFechaFin());
        assertEquals(java.time.LocalDate.of(2026, 1, 1), cerrada.getFechaFin());
        verify(asig).save(abierta);
        verify(asig, never()).save(cerrada);
    }
}
