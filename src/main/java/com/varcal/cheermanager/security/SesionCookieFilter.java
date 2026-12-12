package com.varcal.cheermanager.security;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Convierte la cookie de sesion en un {@code Authorization: Bearer ...} para el resto de la cadena (JwtTokenFilter y los
 * controladores de sesion no cambian). Solo actua si la peticion NO trae ya su propia cabecera Authorization.
 *
 * Defensa CSRF: una peticion que escribe (no GET/HEAD/OPTIONS) y se autentica solo por cookie debe traer un Origin que
 * este en la lista permitida (los navegadores lo envian siempre en esas peticiones). SameSite=Strict ya impide el envio
 * desde otros sitios; esto es la segunda barrera. Sin Origin permitido responde 403.
 *
 * No es un @Component: se registra solo en la cadena de Spring Security (SecurityConfig).
 */
public class SesionCookieFilter extends OncePerRequestFilter {

    private static final Set<String> SEGUROS = Set.of("GET", "HEAD", "OPTIONS");

    private final List<String> origenesPermitidos;

    public SesionCookieFilter(List<String> origenesPermitidos) {
        this.origenesPermitidos = origenesPermitidos;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = request.getHeader("Authorization") == null ? valor(request, SesionCookie.SESION) : null;
        if (token == null) {
            chain.doFilter(request, response);
            return;
        }
        if (!SEGUROS.contains(request.getMethod()) && !origenPermitido(request)) {
            response.setStatus(403);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"success\":false,\"status\":403,\"message\":\"Origen no permitido\"}");
            return;
        }
        chain.doFilter(new ConBearer(request, "Bearer " + token), response);
    }

    boolean origenPermitido(HttpServletRequest request) {
        String origen = request.getHeader("Origin");
        return origen != null && origenesPermitidos.contains(origen);
    }

    static String valor(HttpServletRequest request, String nombre) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (nombre.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                return c.getValue();
            }
        }
        return null;
    }

    /** La misma peticion con una cabecera Authorization anadida. */
    private static final class ConBearer extends HttpServletRequestWrapper {
        private final String bearer;

        ConBearer(HttpServletRequest request, String bearer) {
            super(request);
            this.bearer = bearer;
        }

        @Override
        public String getHeader(String name) {
            return "Authorization".equalsIgnoreCase(name) ? bearer : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return "Authorization".equalsIgnoreCase(name) ? Collections.enumeration(List.of(bearer)) : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            java.util.Set<String> nombres = new java.util.LinkedHashSet<>(Collections.list(super.getHeaderNames()));
            nombres.add("Authorization");
            return Collections.enumeration(nombres);
        }
    }
}
