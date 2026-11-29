package com.varcal.cheermanager.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import com.varcal.cheermanager.Models.Clubes.Club;
import com.varcal.cheermanager.Service.Auth.UsuarioService;
import com.varcal.cheermanager.Service.Clubes.FuncionesService;
import com.varcal.cheermanager.Service.Legal.LegalService;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;
import com.varcal.cheermanager.Tenant.TenantContext;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Con una clave pendiente de cambio (temporal o asignada por un administrador) el servidor solo deja cambiarla, salir
 * y cargar esa pantalla. No basta con que el front redirija: la API se puede llamar directamente.
 */
class JwtTokenFilterClaveTemporalTest {

    private static final int USUARIO = 10;
    private static final String TOKEN = "tok";

    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
    private final UsuarioService usuarioService = mock(UsuarioService.class);
    private final ClubRepository clubRepository = mock(ClubRepository.class);
    private final LegalService legalService = mock(LegalService.class);
    private final FuncionesService funcionesService = mock(FuncionesService.class);
    private final JwtTokenFilter filtro = new JwtTokenFilter(jwtUtil, blacklist, usuarioService, clubRepository,
            legalService, funcionesService);

    private HttpServletResponse response;
    private FilterChain chain;
    private StringWriter cuerpo;

    @BeforeEach
    void sesionValida() throws Exception {
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("a@b.com");
        when(claims.get("permisos")).thenReturn(List.of("ver_usuarios"));
        when(jwtUtil.isTokenValid(TOKEN)).thenReturn(true);
        when(jwtUtil.getClaims(TOKEN)).thenReturn(claims);
        when(jwtUtil.getUserId(TOKEN)).thenReturn((long) USUARIO);
        when(jwtUtil.getClubId(TOKEN)).thenReturn(2);
        Club club = new Club();
        club.setId(2);
        club.setActivo(true);
        club.setVigenteHasta(null);
        when(clubRepository.findById(2)).thenReturn(Optional.of(club));
        when(usuarioService.permisosVigentes(USUARIO)).thenReturn(Optional.of(Set.of("ver_usuarios")));
        when(legalService.clubAlDia()).thenReturn(true);

        response = mock(HttpServletResponse.class);
        chain = mock(FilterChain.class);
        cuerpo = new StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(cuerpo, true));
    }

    @AfterEach
    void limpiar() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    private HttpServletRequest peticion(String metodo, String ruta, boolean conToken) {
        HttpServletRequest r = mock(HttpServletRequest.class);
        when(r.getMethod()).thenReturn(metodo);
        when(r.getRequestURI()).thenReturn(ruta);
        when(r.getContextPath()).thenReturn("");
        if (conToken) {
            when(r.getHeader("Authorization")).thenReturn("Bearer " + TOKEN);
        }
        return r;
    }

    private void pendiente(boolean valor) {
        when(usuarioService.debeCambiarClave(USUARIO)).thenReturn(valor);
    }

    @Test
    void conClavePendienteTambienLasConsultasRecibenUn403ConSuCodigo() throws Exception {
        pendiente(true);
        HttpServletRequest r = peticion("GET", "/api/usuario/listar", true);

        filtro.doFilterInternal(r, response, chain);

        verify(response).setStatus(403);
        assertTrue(cuerpo.toString().contains("\"code\":\"CAMBIO_PASSWORD_REQUERIDO\""), cuerpo.toString());
        verifyNoInteractions(chain);
    }

    @Test
    void conClavePendienteNoPuedeEscribirNiEditarSuPerfil() throws Exception {
        pendiente(true);
        for (String[] caso : new String[][] { { "POST", "/api/pagos" }, { "PUT", "/api/usuario/me" },
                { "DELETE", "/api/usuario/eliminar/3" }, { "POST", "/api/legal/aceptar" } }) {
            filtro.doFilterInternal(peticion(caso[0], caso[1], true), response, chain);
        }
        verify(response, times(4)).setStatus(403);
        verifyNoInteractions(chain);
    }

    /** La lista es exacta: parecerse a una ruta permitida no basta. */
    @Test
    void rutasParecidasALasPermitidasSiguenBloqueadas() throws Exception {
        pendiente(true);
        String[] rutas = { "/api/usuario/me/", "/api/usuario/me2", "/api/change-password/x", "/api/publico",
                "/api/%75suario/listar", "/api/suscripcion/pagar" };
        for (String ruta : rutas) {
            filtro.doFilterInternal(peticion("GET", ruta, true), response, chain);
        }
        verify(response, times(rutas.length)).setStatus(403);
        verifyNoInteractions(chain);
    }

    @Test
    void conClavePendientePuedeCambiarlaSalirYCargarLaPantalla() throws Exception {
        pendiente(true);
        String[][] permitidas = {
                { "POST", "/api/change-password" }, { "POST", "/api/logout" }, { "POST", "/api/refresh-token" },
                { "POST", "/api/login" }, { "POST", "/api/forgot-password" }, { "POST", "/api/reset-password" },
                { "GET", "/api/usuario/me" }, { "GET", "/api/usuario/permisos" }, { "GET", "/api/suscripcion" },
                { "GET", "/api/legal/estado" }, { "POST", "/api/public/preregistro" }, { "GET", "/actuator/health" } };
        for (String[] caso : permitidas) {
            HttpServletRequest r = peticion(caso[0], caso[1], true);
            filtro.doFilterInternal(r, response, chain);
            verify(chain).doFilter(r, response);
        }
        verify(response, never()).setStatus(403);
    }

    @Test
    void conLaClaveAlDiaTodoSigueIgual() throws Exception {
        pendiente(false);
        HttpServletRequest r = peticion("GET", "/api/usuario/listar", true);

        filtro.doFilterInternal(r, response, chain);

        verify(chain).doFilter(r, response);
        verify(response, never()).setStatus(anyInt());
    }

    /** El superadmin en modo soporte usa la cuenta del administrador del club: no le toca cambiarle la clave. */
    @Test
    void laSesionDeSoporteNoQuedaBloqueada() throws Exception {
        pendiente(true);
        when(jwtUtil.esTokenSoporte(TOKEN)).thenReturn(true);
        HttpServletRequest r = peticion("GET", "/api/usuario/listar", true);

        filtro.doFilterInternal(r, response, chain);

        verify(chain).doFilter(r, response);
        verify(usuarioService, never()).debeCambiarClave(anyInt());
    }

    @Test
    void sinSesionNoSeConsultaNadaYDecideSpringSecurity() throws Exception {
        HttpServletRequest r = peticion("GET", "/api/usuario/listar", false);

        filtro.doFilterInternal(r, response, chain);

        verify(chain).doFilter(r, response);
        verify(usuarioService, never()).debeCambiarClave(anyInt());
    }
}
