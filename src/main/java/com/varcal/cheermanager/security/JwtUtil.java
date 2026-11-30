package com.varcal.cheermanager.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Component
public class JwtUtil {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.expiration-ms}")
    private long jwtExpirationMs;

    /**
     * Vida maxima ABSOLUTA de una sesion (S-2). Renovar el token (/api/refresh-token) no la extiende: el token
     * renovado hereda el claim "sesionInicio" y su expiracion nunca pasa de sesionInicio + este tope.
     * Valor por defecto = 12 h (jornada completa); configurable con JWT_MAX_SESSION_MS.
     */
    @Value("${jwt.max-session-ms:43200000}")
    private long maxSessionMs = 12L * 60 * 60 * 1000;

    private Key key;

    @PostConstruct
    public void init() {
        try {
            byte[] keyBytes = Decoders.BASE64.decode(jwtSecret);
            this.key = Keys.hmacShaKeyFor(keyBytes);
        } catch (IllegalArgumentException ex) {
            this.key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Token de un login: la sesion empieza ahora. */
    public String generateToken(Long userId, String email, String rol, List<String> permisos, Integer clubId) {
        return construir(userId, email, rol, permisos, clubId, new Date());
    }

    /**
     * Token de una RENOVACION: conserva el inicio de la sesion original, de modo que la sesion no se pueda
     * alargar indefinidamente renovando (ver maxSessionMs).
     */
    public String generateTokenRenovado(Long userId, String email, String rol, List<String> permisos, Integer clubId,
            Date sesionInicio) {
        return construir(userId, email, rol, permisos, clubId, sesionInicio);
    }

    private String construir(Long userId, String email, String rol, List<String> permisos, Integer clubId,
            Date sesionInicio) {
        Date now = new Date();
        long finSesion = sesionInicio.getTime() + maxSessionMs;
        // La expiracion nunca pasa del fin de la sesion: asi la sesion termina justo en el tope, sin dejar un token vivo despues.
        Date expiryDate = new Date(Math.min(now.getTime() + jwtExpirationMs, finSesion));

        return Jwts.builder()
                .setSubject(email)
                .setIssuedAt(now)
                .setExpiration(expiryDate)
                .claim("userId", userId)
                .claim("clubId", clubId)
                .claim("roles", rol)
                .claim("permisos", permisos)
                .claim("sesionInicio", sesionInicio.getTime())
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /**
     * Inicio de la sesion a la que pertenece el token. Los tokens emitidos antes de este cambio no traen el claim:
     * se usa su fecha de emision (la primera renovacion los "ancla"; nadie queda fuera al desplegar).
     */
    public Date getSesionInicio(String token) {
        Claims claims = getClaims(token);
        Object v = claims.get("sesionInicio");
        if (v instanceof Number n) {
            return new Date(n.longValue());
        }
        return claims.getIssuedAt();
    }

    /** true si la sesion del token ya supero la vida maxima absoluta: no se puede renovar. */
    public boolean sesionAgotada(String token) {
        return System.currentTimeMillis() >= getSesionInicio(token).getTime() + maxSessionMs;
    }

    /**
     * Token de SOPORTE: el superadmin entra a un club como su administrador. Lleva soporte=true (el refresh lo
     * rechaza), el nombre del club y quien lo pidio; la duracion la fija quien lo emite (corta).
     */
    public String generateTokenSoporte(Long userId, String email, String rol, List<String> permisos, Integer clubId,
            String clubNombre, String superadminEmail, long duracionMs) {
        Date now = new Date();
        return Jwts.builder()
                .setSubject(email)
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + duracionMs))
                .claim("userId", userId)
                .claim("clubId", clubId)
                .claim("roles", rol)
                .claim("permisos", permisos)
                .claim("soporte", true)
                .claim("soporteClub", clubNombre)
                .claim("soportePor", superadminEmail)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /** true si es un token de soporte (ver generateTokenSoporte). */
    public boolean esTokenSoporte(String token) {
        return Boolean.TRUE.equals(getClaims(token).get("soporte"));
    }

    public Claims getClaims(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    public boolean isTokenValid(String token) {
        try {
            Claims claims = getClaims(token);
            return claims.getExpiration().after(new Date());
        } catch (Exception ex) {
            return false;
        }
    }

    public Long getUserId(String token) {
        Claims claims = getClaims(token);
        return ((Number) claims.get("userId")).longValue();
    }

    /** Club (tenant) del token; null si es un token anterior a la Fase 1 (se rechaza en el filtro). */
    public Integer getClubId(String token) {
        Object v = getClaims(token).get("clubId");
        return v instanceof Number n ? n.intValue() : null;
    }

    public String getUserEmail(String token) {
        Claims claims = getClaims(token);
        return claims.getSubject();
    }

    public List<String> getPermisos(String token) {
        Claims claims = getClaims(token);
        Object value = claims.get("permisos");
        if (value instanceof List) {
            return (List<String>) value;
        }
        return List.of();
    }
}