package com.varcal.cheermanager.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Service.Auth.AuthService;
import com.varcal.cheermanager.Service.Auth.PasswordResetNotifier;
import com.varcal.cheermanager.Service.Auth.UsuarioService;
import com.varcal.cheermanager.repository.Auth.UserRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock UserRepository userRepository;
    @Mock UsuarioService usuarioService;
    @Mock JwtUtil jwtUtil;
    @Mock PasswordResetNotifier notifier;
    @InjectMocks AuthService service;

    private Usuario usuario;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "maxLoginAttempts", 3);
        ReflectionTestUtils.setField(service, "lockDurationMinutes", 15);
        ReflectionTestUtils.setField(service, "resetPasswordTokenExpirationMinutes", 15);
        usuario = new Usuario();
        usuario.setId(1);
        usuario.setEmail("a@b.com");
        usuario.setUsername("a");
        usuario.setPasswordHash(BCrypt.hashpw("Correcta123", BCrypt.gensalt(4)));
    }

    @Test
    void emailInexistenteYClaveIncorrectaDanElMismoError() {
        when(userRepository.findByEmail("no@existe.com")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("a@b.com")).thenReturn(Optional.of(usuario));
        assertEquals("invalid_credentials", service.authenticate("no@existe.com", "x").getErrorCode());
        assertEquals("invalid_credentials", service.authenticate("a@b.com", "mala").getErrorCode());
    }

    @Test
    void cadaClaveMalaSeAnotaDeFormaAtomicaYNoSeGuardaLaEntidad() {
        when(userRepository.findByEmail("a@b.com")).thenReturn(Optional.of(usuario));
        for (int i = 0; i < 3; i++) {
            assertEquals("invalid_credentials", service.authenticate("a@b.com", "mala").getErrorCode());
        }
        verify(userRepository, times(3)).registrarIntentoFallido(eq(1), eq(3), any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void conLaCuentaBloqueadaNoSeAcumulanIntentosYSoloSeSabeConLaClaveCorrecta() {
        usuario.setBloqueado(true);
        usuario.setBloqueadoHasta(LocalDateTime.now().plusMinutes(10));
        when(userRepository.findByEmail("a@b.com")).thenReturn(Optional.of(usuario));
        // clave mala + cuenta bloqueada => invalid_credentials y sin contar
        assertEquals("invalid_credentials", service.authenticate("a@b.com", "mala").getErrorCode());
        verify(userRepository, never()).registrarIntentoFallido(any(), anyInt(), any());
        // clave correcta + bloqueada => account_locked (solo para el log; el controlador responde igual que a una clave mala)
        assertEquals("account_locked", service.authenticate("a@b.com", "Correcta123").getErrorCode());
    }

    @Test
    void elBloqueoExpiraSolo() {
        usuario.setBloqueado(true);
        usuario.setIntentosFallidos(3);
        usuario.setBloqueadoHasta(LocalDateTime.now().minusMinutes(1));
        when(userRepository.findByEmail("a@b.com")).thenReturn(Optional.of(usuario));
        when(usuarioService.obtenerPermisos(1)).thenReturn(Set.of("ver_deportista"));
        when(jwtUtil.generateToken(any(), any(), any(), any(), any())).thenReturn("tok");
        AuthService.LoginResult r = service.authenticate("a@b.com", "Correcta123");
        assertTrue(r.isSuccess());
        assertFalse(usuario.getBloqueado());
        assertEquals(0, usuario.getIntentosFallidos());
    }

    @Test
    void forgotPasswordNoDevuelveTokenYGuardaSoloElHash() {
        when(userRepository.findByEmail("a@b.com")).thenReturn(Optional.of(usuario));
        service.forgotPassword("a@b.com");
        org.mockito.ArgumentCaptor<String> tok = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(notifier).enviar(eq("a@b.com"), eq("a"), tok.capture());
        assertNotEquals(tok.getValue(), usuario.getTokenResetPassword()); // se guarda el hash, no el token
        assertEquals(64, usuario.getTokenResetPassword().length());      // SHA-256 hex
    }

    @Test
    void forgotPasswordConEmailInexistenteNoHaceNadaNiFalla() {
        when(userRepository.findByEmail("no@existe.com")).thenReturn(Optional.empty());
        assertDoesNotThrow(() -> service.forgotPassword("no@existe.com"));
        verifyNoInteractions(notifier);
    }

    @Test
    void resetRechazaClaveDebilYTokenInvalido() {
        assertEquals("weak_password", service.resetPassword("t", "123").getErrorCode());
        when(userRepository.findByTokenResetPassword(any())).thenReturn(Optional.empty());
        assertEquals("token_invalid", service.resetPassword("t", "ClaveNueva123").getErrorCode());
    }

    @Test
    void cambiarLaClavePorLaMismaSeRechazaYSigueObligado() {
        usuario.setRequiereCambioPassword(true);
        when(userRepository.findById(1L)).thenReturn(Optional.of(usuario));

        AuthService.PasswordChangeResult r = service.changePassword(1L, "Correcta123", "Correcta123");

        assertEquals("same_password", r.getErrorCode());
        assertTrue(usuario.getRequiereCambioPassword());
        verify(userRepository, never()).save(any());
    }

    @Test
    void cambiarLaClavePorOtraQuitaLaObligacion() {
        usuario.setRequiereCambioPassword(true);
        when(userRepository.findById(1L)).thenReturn(Optional.of(usuario));

        assertTrue(service.changePassword(1L, "Correcta123", "OtraDistinta456").isSuccess());

        assertFalse(usuario.getRequiereCambioPassword());
        assertTrue(BCrypt.checkpw("OtraDistinta456", usuario.getPasswordHash()));
    }

    @Test
    void recuperarConLaMismaClaveSeRechazaSinConsumirElEnlace() {
        usuario.setRequiereCambioPassword(true);
        usuario.setTokenResetPassword(AuthService.sha256("t"));
        usuario.setTokenResetPasswordExpiracion(LocalDateTime.now().plusMinutes(5));
        when(userRepository.findByTokenResetPassword(AuthService.sha256("t"))).thenReturn(Optional.of(usuario));

        assertEquals("same_password", service.resetPassword("t", "Correcta123").getErrorCode());
        assertTrue(usuario.getRequiereCambioPassword());
        assertNotNull(usuario.getTokenResetPassword());

        assertTrue(service.resetPassword("t", "OtraDistinta456").isSuccess());
        assertFalse(usuario.getRequiereCambioPassword());
        assertNull(usuario.getTokenResetPassword());
    }
}
