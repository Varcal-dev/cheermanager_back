package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCrypt;

import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Cuentas de acceso: alta, clave temporal y vinculo usuario-deportista. */
class CuentaAccesoServiceTest {

    TenantLookupRepository lookup;
    RolRepository roles;
    UserRepository usuarios;
    DeportistaRepository deportistas;
    CuentaAccesoService servicio;

    @BeforeEach
    void setUp() {
        lookup = mock(TenantLookupRepository.class);
        roles = mock(RolRepository.class);
        usuarios = mock(UserRepository.class);
        deportistas = mock(DeportistaRepository.class);
        servicio = new CuentaAccesoService();
        Fakes.inyectar(servicio, "tenantLookup", lookup);
        Fakes.inyectar(servicio, "rolRepository", roles);
        Fakes.inyectar(servicio, "userRepository", usuarios);
        Fakes.inyectar(servicio, "deportistaRepository", deportistas);
        when(usuarios.save(any(Usuario.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void elUsernameLlevaNombreApellidoYUnNumeroConsecutivo() {
        when(lookup.contarUsernamesConPrefijo("ana.perez")).thenReturn(2L);
        assertEquals("ana.perez_3", servicio.generarUsername("Ana Maria", "Perez Gomez"));
    }

    @Test
    void siElNumeroDelConteoYaEstaUsadoSigueHastaUnoLibre() {
        // Tras anonimizar o borrar usuarios el conteo (2) apunta a un numero ya ocupado.
        when(lookup.contarUsernamesConPrefijo("ana.perez")).thenReturn(2L);
        when(lookup.usernameExisteEnAlgunClub("ana.perez_3")).thenReturn(true);
        when(lookup.emailExisteEnAlgunClub("ana.perez_4@cheermanager.com")).thenReturn(true);
        assertEquals("ana.perez_5", servicio.generarUsername("Ana", "Perez"));
    }

    @Test
    void personaNuevaYUsuarioVanJuntosYUnUsernameRepetidoNoGuardaLaPersona() {
        com.varcal.cheermanager.repository.Personas.PersonaRepository personas =
                mock(com.varcal.cheermanager.repository.Personas.PersonaRepository.class);
        Fakes.inyectar(servicio, "personaRepository", personas);
        when(personas.save(any(Persona.class))).thenAnswer(i -> i.getArgument(0));
        when(lookup.usernameExisteEnAlgunClub("repetido")).thenReturn(true);

        assertThrows(RuntimeException.class, () -> servicio.registrarUsuarioConPersonaNueva(
                new Persona(), "repetido", "r@x.co", "Secreta123", null, true));
        verify(personas, never()).save(any(Persona.class));

        when(roles.findByNombre("Deportista")).thenReturn(Optional.of(new Rol()));
        Usuario u = servicio.registrarUsuarioConPersonaNueva(new Persona(), "libre", "l@x.co", "Secreta123", null, true);
        assertNotNull(u.getPersona());
        verify(personas).save(any(Persona.class));
    }

    @Test
    void unaPersonaNoPuedeTenerDosUsuarios() {
        Persona p = new Persona();
        p.setId(7);
        when(usuarios.findByPersona(p)).thenReturn(Optional.of(new Usuario()));
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> servicio.registrarUsuario(p, "otro", "o@x.co", "Secreta123", null, true));
        assertTrue(e.getMessage().contains("ya tiene un usuario"));
        verify(usuarios, never()).save(any(Usuario.class));
    }

    @Test
    void registrarGuardaLaClaveCifradaYRespetaElRolPedido() {
        Rol rol = new Rol();
        rol.setId(3);
        when(roles.findById(3)).thenReturn(Optional.of(rol));

        Usuario u = servicio.registrarUsuario(new Persona(), "ana", "ana@x.co", "Secreta123", 3, true);

        assertSame(rol, u.getRol());
        assertTrue(u.getActivo());
        assertTrue(u.getRequiereCambioPassword());
        assertNotEquals("Secreta123", u.getPasswordHash());
        assertTrue(BCrypt.checkpw("Secreta123", u.getPasswordHash()));
    }

    @Test
    void sinRolSeUsaDeportista() {
        Rol dep = new Rol();
        when(roles.findByNombre("Deportista")).thenReturn(Optional.of(dep));
        assertSame(dep, servicio.registrarUsuario(null, "ana", "ana@x.co", "x", null).getRol());
    }

    @Test
    void unUsernameOUnCorreoYaUsadosEnCualquierClubSeRechazan() {
        when(lookup.usernameExisteEnAlgunClub("ana")).thenReturn(true);
        assertThrows(RuntimeException.class, () -> servicio.registrarUsuario(null, "ana", "a@x.co", "x", null));
        when(lookup.usernameExisteEnAlgunClub("ana")).thenReturn(false);
        when(lookup.emailExisteEnAlgunClub("a@x.co")).thenReturn(true);
        assertThrows(RuntimeException.class, () -> servicio.registrarUsuario(null, "ana", "a@x.co", "x", null));
        verify(usuarios, never()).save(any());
    }

    @Test
    void laClaveTemporalDesbloqueaYObligaACambiarla() {
        Usuario u = new Usuario();
        u.setId(5);
        u.setBloqueado(true);
        u.setIntentosFallidos(4);
        u.setRequiereCambioPassword(false);
        when(usuarios.findById(5L)).thenReturn(Optional.of(u));

        String clave = servicio.restablecerClaveTemporal(5L);

        assertTrue(BCrypt.checkpw(clave, u.getPasswordHash()));
        assertTrue(u.getRequiereCambioPassword());
        assertFalse(u.getBloqueado());
        assertEquals(Integer.valueOf(0), u.getIntentosFallidos());
        assertNull(u.getTokenResetPassword());
    }

    @Test
    void noSeVinculaUnUsuarioQueYaTienePersona() {
        Deportista d = deportista();
        Usuario u = new Usuario();
        u.setId(9);
        u.setUsername("otro");
        u.setPersona(new Persona());
        when(usuarios.findById(9L)).thenReturn(Optional.of(u));

        assertThrows(RuntimeException.class, () -> servicio.vincularDeportistaConUsuario(1, 9));
        verify(usuarios, never()).save(any());
    }

    @Test
    void noSeVinculaUnDeportistaQueYaTieneOtroUsuario() {
        Deportista d = deportista();
        Usuario nuevo = new Usuario();
        nuevo.setId(9);
        Usuario existente = new Usuario();
        existente.setId(4);
        existente.setUsername("ya");
        when(usuarios.findById(9L)).thenReturn(Optional.of(nuevo));
        when(usuarios.findByPersona(d.getPersona())).thenReturn(Optional.of(existente));

        assertThrows(RuntimeException.class, () -> servicio.vincularDeportistaConUsuario(1, 9));
    }

    @Test
    void vincularYDesvincularCambianSoloLaPersona() {
        Deportista d = deportista();
        Usuario u = new Usuario();
        u.setId(9);
        when(usuarios.findById(9L)).thenReturn(Optional.of(u));
        when(usuarios.findByPersona(d.getPersona())).thenReturn(Optional.empty());

        servicio.vincularDeportistaConUsuario(1, 9);
        assertSame(d.getPersona(), u.getPersona());

        when(usuarios.findByPersona(d.getPersona())).thenReturn(Optional.of(u));
        servicio.desvinculcarDeportistaDeUsuario(1);
        assertNull(u.getPersona());
    }

    @Test
    void sinUsuarioVinculadoSeAvisa() {
        Deportista d = deportista();
        when(usuarios.findByPersona(d.getPersona())).thenReturn(Optional.empty());
        assertThrows(RuntimeException.class, () -> servicio.obtenerUsuarioDeDeportista(1));
        assertThrows(RuntimeException.class, () -> servicio.desvinculcarDeportistaDeUsuario(1));
    }

    private Deportista deportista() {
        Deportista d = new Deportista();
        d.setId(1);
        d.setPersona(new Persona());
        when(deportistas.findById(1)).thenReturn(Optional.of(d));
        return d;
    }
}
