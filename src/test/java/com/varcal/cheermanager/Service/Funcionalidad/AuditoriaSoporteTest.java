package com.varcal.cheermanager.Service.Funcionalidad;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Funcionalidad.Auditoria;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Funcionalidad.AuditoriaRepository;

/** S4: lo que se hace desde una sesion de soporte queda atribuido al superadmin que la abrio. */
class AuditoriaSoporteTest {

    private final AuditoriaRepository auditoriaRepository = mock(AuditoriaRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final AuditoriaService servicio = new AuditoriaService();

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private Auditoria registrarConDetalles(Map<String, Object> detalles) {
        ReflectionTestUtils.setField(servicio, "auditoriaRepository", auditoriaRepository);
        ReflectionTestUtils.setField(servicio, "userRepository", userRepository);
        Usuario admin = new Usuario();
        admin.setId(7);
        when(userRepository.findById(7L)).thenReturn(Optional.of(admin));
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("admin", "x", java.util.List.of());
        auth.setDetails(detalles);
        SecurityContextHolder.getContext().setAuthentication(auth);

        servicio.registrar("personas", Auditoria.AccionEnum.UPDATE, 3, "{}", "{}");

        ArgumentCaptor<Auditoria> cap = ArgumentCaptor.forClass(Auditoria.class);
        verify(auditoriaRepository).save(cap.capture());
        return cap.getValue();
    }

    @Test
    void conSesionDeSoporteSeAnotaElSuperadmin() {
        Map<String, Object> d = new HashMap<>();
        d.put("userId", 7L);
        d.put("soporte", true);
        d.put("soportePor", "root@plataforma.test");
        assertEquals("root@plataforma.test", registrarConDetalles(d).getSoportePor());
    }

    @Test
    void unaTareaProgramadaQuedaAuditadaComoSistemaYSinTareaNoSeAudita() {
        ReflectionTestUtils.setField(servicio, "auditoriaRepository", auditoriaRepository);
        ReflectionTestUtils.setField(servicio, "userRepository", userRepository);

        servicio.registrar("facturas", Auditoria.AccionEnum.INSERT, 1, null, "{}");
        verify(auditoriaRepository, never()).save(any());

        AuditoriaService.comoSistema(() -> {
            servicio.registrar("facturas", Auditoria.AccionEnum.INSERT, 1, null, "{}");
            return null;
        });
        ArgumentCaptor<Auditoria> cap = ArgumentCaptor.forClass(Auditoria.class);
        verify(auditoriaRepository).save(cap.capture());
        assertNull(cap.getValue().getUsuario());
        assertEquals("SISTEMA", cap.getValue().getIpUsuario());

        // y despues de la tarea vuelve a no auditar sin usuario
        servicio.registrar("facturas", Auditoria.AccionEnum.INSERT, 2, null, "{}");
        verify(auditoriaRepository, times(1)).save(any());
    }

    @Test
    void sinSoporteNoSeAnotaNadie() {
        Map<String, Object> d = new HashMap<>();
        d.put("userId", 7L);
        d.put("soporte", false);
        assertNull(registrarConDetalles(d).getSoportePor());
    }
}
