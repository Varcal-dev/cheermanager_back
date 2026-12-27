package com.varcal.cheermanager.Controller.Reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.varcal.cheermanager.Service.Auth.UsuarioService;
import com.varcal.cheermanager.Service.Reportes.AnalisisService;
import com.varcal.cheermanager.Service.Reportes.AnalisisService.Analisis;
import com.varcal.cheermanager.Service.Reportes.AnalisisService.MesAnalisis;
import com.varcal.cheermanager.Service.Reportes.AnalisisService.Resumen;

/** T3: /reportes/analisis no muestra dinero cobrado a quien no tiene permiso de finanzas. */
class AnalisisDineroPermisoTest {

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private Analisis datos() {
        MesAnalisis m = new MesAnalisis("2026-11", 3, 10, 8, 80.0, 12, 90.0, 4.5, 6, new BigDecimal("1500000"), 1, 0);
        Resumen r = new Resumen(3, 80.0, 90.0, 4.5, new BigDecimal("1500000"), 1, 0);
        return new Analisis(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), r, List.of(m), List.of(), List.of());
    }

    private ReportesController controlador(Set<String> permisos) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("a@b.com", "tok", List.of());
        auth.setDetails(Map.of("userId", 5L, "soporte", false));
        SecurityContextHolder.getContext().setAuthentication(auth);
        UsuarioService usuarios = mock(UsuarioService.class);
        when(usuarios.obtenerPermisos(5)).thenReturn(permisos);
        AnalisisService analisis = mock(AnalisisService.class);
        when(analisis.analizar(any(), any(), any())).thenReturn(datos());
        return new ReportesController(null, null, analisis, usuarios);
    }

    @Test
    void sinPermisoDeFinanzasElCobradoSaleVacioYLoDemasSeConserva() {
        Analisis a = controlador(Set.of("ver_dash_organizacion")).analisis(null, null);
        assertNull(a.meses().get(0).cobrado());
        assertNull(a.resumen().cobrado());
        assertEquals(10, a.meses().get(0).sesiones());
        assertEquals(3, a.resumen().altas());
    }

    @Test
    void conPermisoDeFinanzasElCobradoSeMuestra() {
        Analisis a = controlador(Set.of("ver_dash_organizacion", "ver_dash_finanzas")).analisis(null, null);
        assertNotNull(a.meses().get(0).cobrado());
        assertEquals(new BigDecimal("1500000"), a.resumen().cobrado());
    }
}
