package com.varcal.cheermanager.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Date;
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
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Al cambiar o restablecer la clave, los tokens emitidos antes dejan de autenticar (S1). */
class JwtTokenFilterSesionesCerradasTest {

    private static final int USUARIO = 10;
    private static final String TOKEN = "tok";
    private static final long CAMBIO = 1_800_000_000_000L; // instante del cambio de clave (ms)

    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final UsuarioService usuarioService = mock(UsuarioService.class);
    private final ClubRepository clubRepository = mock(ClubRepository.class);
    private final LegalService legalService = mock(LegalService.class);
    private final JwtTokenFilter filtro = new JwtTokenFilter(jwtUtil, mock(TokenBlacklistService.class), usuarioService,
            clubRepository, legalService, mock(FuncionesService.class));
    private final Claims claims = mock(Claims.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);
    private final FilterChain chain = mock(FilterChain.class);
    private boolean autenticado;

    @BeforeEach
    void sesionValida() {
        when(claims.getSubject()).thenReturn("a@b.com");
        when(claims.get("permisos")).thenReturn(List.of("ver_usuarios"));
        when(jwtUtil.isTokenValid(TOKEN)).thenReturn(true);
        when(jwtUtil.getClaims(TOKEN)).thenReturn(claims);
        when(jwtUtil.getUserId(TOKEN)).thenReturn((long) USUARIO);
        when(jwtUtil.getClubId(TOKEN)).thenReturn(2);
        Club club = new Club();
        club.setId(2);
        club.setActivo(true);
        when(clubRepository.findById(2)).thenReturn(Optional.of(club));
        when(usuarioService.permisosVigentes(USUARIO)).thenReturn(Optional.of(Set.of("ver_usuarios")));
        when(usuarioService.debeCambiarClave(USUARIO)).thenReturn(false);
        when(legalService.clubAlDia()).thenReturn(true);
    }

    @AfterEach
    void limpiar() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    private boolean pasaConToken(long emitidoMs) throws Exception {
        when(claims.getIssuedAt()).thenReturn(new Date(emitidoMs));
        HttpServletRequest r = mock(HttpServletRequest.class);
        when(r.getMethod()).thenReturn("GET");
        when(r.getRequestURI()).thenReturn("/api/usuario/listar");
        when(r.getContextPath()).thenReturn("");
        when(r.getHeader("Authorization")).thenReturn("Bearer " + TOKEN);
        doAnswer(inv -> {
            autenticado = SecurityContextHolder.getContext().getAuthentication() != null;
            return null;
        }).when(chain).doFilter(any(), any());
        autenticado = false;
        filtro.doFilterInternal(r, response, chain);
        return autenticado;
    }

    @Test
    void tokenEmitidoAntesDelCambioDeClaveYaNoAutentica() throws Exception {
        when(usuarioService.sesionesDesdeMs(USUARIO)).thenReturn(CAMBIO);
        assertFalse(pasaConToken(CAMBIO - 60_000));
    }

    @Test
    void tokenEmitidoEnElMismoSegundoDelCambioSiAutentica() throws Exception {
        when(usuarioService.sesionesDesdeMs(USUARIO)).thenReturn(CAMBIO + 700);
        assertTrue(pasaConToken(CAMBIO)); // la fecha del token va en segundos
    }

    @Test
    void tokenPosteriorAlCambioAutentica() throws Exception {
        when(usuarioService.sesionesDesdeMs(USUARIO)).thenReturn(CAMBIO);
        assertTrue(pasaConToken(CAMBIO + 5_000));
    }

    @Test
    void sinCierreDeSesionesTodoSigueIgual() throws Exception {
        when(usuarioService.sesionesDesdeMs(USUARIO)).thenReturn(0L);
        assertTrue(pasaConToken(1_000L));
    }
}
