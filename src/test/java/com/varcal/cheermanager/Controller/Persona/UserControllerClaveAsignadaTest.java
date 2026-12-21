package com.varcal.cheermanager.Controller.Persona;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.varcal.cheermanager.DTO.Ath.UsuarioDTO;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Service.Auth.JerarquiaAccesoService;
import com.varcal.cheermanager.Service.Persona.PersonaService;
import com.varcal.cheermanager.Service.Persona.CuentaAccesoService;
import com.varcal.cheermanager.repository.Auth.UserRepository;

/** Una clave que escribe otra persona (al crear el usuario o al editarlo) obliga a su dueño a cambiarla. */
@ExtendWith(MockitoExtension.class)
class UserControllerClaveAsignadaTest {

    private static final int ADMIN = 1;
    private static final int OTRO = 7;

    @Mock UserRepository userRepository;
    @Mock PersonaService personaService;
    @Mock CuentaAccesoService cuentaService;
    @Mock JerarquiaAccesoService jerarquia;
    @InjectMocks UserController controller;

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private void sesion(int userId, boolean soporte) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("a@b.com", "tok", List.of());
        auth.setDetails(Map.of("userId", (long) userId, "soporte", soporte));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private Usuario editar(int id, String clave) {
        Usuario u = new Usuario();
        u.setId(id);
        when(userRepository.findById((long) id)).thenReturn(Optional.of(u));
        when(userRepository.save(any())).thenReturn(u);
        UsuarioDTO dto = new UsuarioDTO();
        dto.setUsername("ana");
        dto.setEmail("ana@club.test");
        dto.setPassword(clave);
        assertEquals(200, controller.actualizarUsuario(id, dto).getStatusCode().value());
        return u;
    }

    @Test
    void cambiarLaClaveDeOtroLoObligaACambiarla() {
        sesion(ADMIN, false);
        assertTrue(editar(OTRO, "ClaveNueva123").getRequiereCambioPassword());
    }

    /** La propia clave (y el propio correo) se cambian en el perfil / cambiar contrasena, donde piden la clave actual. */
    @Test
    void laPropiaClaveNoSeCambiaPorElFormularioDeAdministracion() {
        sesion(ADMIN, false);
        Usuario u = new Usuario();
        u.setId(ADMIN);
        when(userRepository.findById((long) ADMIN)).thenReturn(Optional.of(u));
        UsuarioDTO dto = new UsuarioDTO();
        dto.setUsername("ana");
        dto.setEmail("ana@club.test");
        dto.setPassword("ClaveNueva123");
        assertEquals(403, controller.actualizarUsuario(ADMIN, dto).getStatusCode().value());
        verify(userRepository, never()).save(any());
    }

    /** En soporte el token es del administrador del club, pero quien escribe la clave es el superadmin. */
    @Test
    void enSoporteCambiarLaClaveDelAdministradorSiObliga() {
        sesion(ADMIN, true);
        assertTrue(editar(ADMIN, "ClaveNueva123").getRequiereCambioPassword());
    }

    @Test
    void editarSinTocarLaClaveNoCambiaLaMarca() {
        sesion(ADMIN, false);
        assertFalse(editar(OTRO, "").getRequiereCambioPassword());
        assertFalse(editar(OTRO, null).getRequiereCambioPassword());
    }

    @Test
    void nadieSeGeneraUnaClaveTemporalASiMismo() {
        sesion(ADMIN, false);
        assertEquals(400, controller.claveTemporal(ADMIN).getStatusCode().value());
        verifyNoInteractions(cuentaService);
    }

    @Test
    void siSePuedeGenerarParaOtroYEnSoporteParaElAdministrador() {
        when(cuentaService.restablecerClaveTemporal(anyLong())).thenReturn("Temporal123");

        sesion(ADMIN, false);
        assertEquals(200, controller.claveTemporal(OTRO).getStatusCode().value());
        sesion(ADMIN, true);
        assertEquals(200, controller.claveTemporal(ADMIN).getStatusCode().value());
    }

    @Test
    void crearUnUsuarioConClaveLoObligaACambiarla() {
        UsuarioDTO dto = new UsuarioDTO();
        dto.setUsername("nuevo");
        dto.setEmail("nuevo@club.test");
        dto.setPassword("ClaveInicial123");
        Usuario creado = new Usuario();
        creado.setId(OTRO);
        when(cuentaService.registrarUsuario(null, "nuevo", "nuevo@club.test", "ClaveInicial123", null, true))
                .thenReturn(creado);

        assertEquals(200, controller.registrarUsuario(dto).getStatusCode().value());

        verify(cuentaService).registrarUsuario(null, "nuevo", "nuevo@club.test", "ClaveInicial123", null, true);
    }
}
