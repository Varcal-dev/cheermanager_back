package com.varcal.cheermanager.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import io.jsonwebtoken.Claims;

/**
 * S-2: renovar el token no debe alargar la sesion sin limite. El token renovado hereda el inicio de la sesion
 * original (claim "sesionInicio") y su expiracion nunca pasa de sesionInicio + tope.
 */
class JwtUtilSesionMaximaTest {

    private static final long HORA_MS = 60L * 60 * 1000;
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = nuevo(HORA_MS, 12 * HORA_MS);
    }

    private static JwtUtil nuevo(long expiracionMs, long topeMs) {
        JwtUtil j = new JwtUtil();
        ReflectionTestUtils.setField(j, "jwtSecret",
                "dGVzdC1zZWNyZXRvLXBhcmEtcHJ1ZWJhcy1kZS1jaGVlcm1hbmFnZXItbWluaW1vLTMyLWJ5dGVzLW9rLW9r");
        ReflectionTestUtils.setField(j, "jwtExpirationMs", expiracionMs);
        ReflectionTestUtils.setField(j, "maxSessionMs", topeMs);
        j.init();
        return j;
    }

    private String login() {
        return jwtUtil.generateToken(1L, "a@b.co", "ADMIN", List.of("ver_deportistas"), 7);
    }

    private String renovado(Date sesionInicio) {
        return jwtUtil.generateTokenRenovado(1L, "a@b.co", "ADMIN", List.of("ver_deportistas"), 7, sesionInicio);
    }

    @Test
    void elLoginMarcaElInicioDeLaSesionAhora() {
        long antes = System.currentTimeMillis();
        String token = login();
        long inicio = jwtUtil.getSesionInicio(token).getTime();
        assertTrue(inicio >= antes && inicio <= System.currentTimeMillis());
        assertFalse(jwtUtil.sesionAgotada(token));
    }

    @Test
    void renovarConservaElInicioDeLaSesionOriginal() {
        Date inicio = new Date(System.currentTimeMillis() - 5 * HORA_MS);
        String token = renovado(inicio);
        assertEquals(inicio.getTime(), jwtUtil.getSesionInicio(token).getTime());
        // y una segunda renovacion tampoco lo reinicia
        String otra = renovado(jwtUtil.getSesionInicio(token));
        assertEquals(inicio.getTime(), jwtUtil.getSesionInicio(otra).getTime());
    }

    @Test
    void laExpiracionNuncaPasaDelFinDeLaSesion() {
        // La sesion empezo hace 11,5 h: solo quedan 30 min de tope aunque el token normal dure 60.
        Date inicio = new Date(System.currentTimeMillis() - (11 * HORA_MS + HORA_MS / 2));
        Claims c = jwtUtil.getClaims(renovado(inicio));
        long finSesion = inicio.getTime() + 12 * HORA_MS;
        assertTrue(c.getExpiration().getTime() <= finSesion,
                "el token renovado no puede vivir mas alla del tope de la sesion");
        assertTrue(c.getExpiration().getTime() > System.currentTimeMillis());
    }

    @Test
    void conTiempoDeSobraElTokenDuraSuVigenciaNormal() {
        Claims c = jwtUtil.getClaims(renovado(new Date()));
        long segundos = (c.getExpiration().getTime() - c.getIssuedAt().getTime()) / 1000;
        assertEquals(3600, segundos);
    }

    @Test
    void unaSesionQueSuperoElTopeEstaAgotada() {
        Date inicio = new Date(System.currentTimeMillis() - 13 * HORA_MS);
        // Un token con inicio viejo pero aun vigente (emitido recien con otro tope) se detecta como agotado.
        JwtUtil largo = nuevo(HORA_MS, 24 * HORA_MS);
        String token = largo.generateTokenRenovado(1L, "a@b.co", "ADMIN", List.of(), 7, inicio);
        ReflectionTestUtils.setField(jwtUtil, "maxSessionMs", 12 * HORA_MS);
        assertTrue(jwtUtil.sesionAgotada(token));
    }

    @Test
    void unTokenAnteriorAlCambioSinClaimUsaSuFechaDeEmision() {
        // Token "viejo": firmado igual pero sin sesionInicio.
        String viejo = io.jsonwebtoken.Jwts.builder()
                .setSubject("a@b.co")
                .setIssuedAt(new Date(System.currentTimeMillis() - 2 * HORA_MS))
                .setExpiration(new Date(System.currentTimeMillis() + HORA_MS))
                .claim("userId", 1L).claim("clubId", 7)
                .signWith((java.security.Key) ReflectionTestUtils.getField(jwtUtil, "key"),
                        io.jsonwebtoken.SignatureAlgorithm.HS256)
                .compact();
        Date inicio = jwtUtil.getSesionInicio(viejo);
        assertEquals(jwtUtil.getClaims(viejo).getIssuedAt().getTime(), inicio.getTime());
        assertFalse(jwtUtil.sesionAgotada(viejo));
    }

    @Test
    void elDefaultDeLaAplicacionEsDe12Horas() throws Exception {
        java.util.Properties p = new java.util.Properties();
        try (java.io.FileInputStream in = new java.io.FileInputStream("src/main/resources/application.properties")) {
            p.load(in);
        }
        assertEquals("${JWT_MAX_SESSION_MS:43200000}", p.getProperty("jwt.max-session-ms"));
        assertEquals(12L * HORA_MS, 43200000L);
    }
}
