package com.varcal.cheermanager.security;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

/** La cookie de sesion se convierte en Bearer, con defensa CSRF por Origin en las escrituras. */
class SesionCookieFilterTest {

    private static final String FRONT = "https://app.club.com";
    private final SesionCookieFilter filtro = new SesionCookieFilter(List.of(FRONT));

    private MockHttpServletRequest peticion(String metodo, String origen, String cookie) {
        MockHttpServletRequest r = new MockHttpServletRequest(metodo, "/api/algo");
        if (origen != null) r.addHeader("Origin", origen);
        if (cookie != null) r.setCookies(new Cookie(SesionCookie.SESION, cookie));
        return r;
    }

    private MockHttpServletResponse correr(MockHttpServletRequest req, AtomicReference<HttpServletRequest> visto) throws Exception {
        MockHttpServletResponse resp = new MockHttpServletResponse();
        FilterChain cadena = (rq, rs) -> visto.set((HttpServletRequest) rq);
        filtro.doFilter(req, resp, cadena);
        return resp;
    }

    @Test
    void unaLecturaConCookieLlegaComoBearer() throws Exception {
        AtomicReference<HttpServletRequest> visto = new AtomicReference<>();
        MockHttpServletResponse resp = correr(peticion("GET", null, "tok123"), visto);
        assertEquals(200, resp.getStatus());
        assertEquals("Bearer tok123", visto.get().getHeader("Authorization"));
        assertEquals("Bearer tok123", visto.get().getHeaders("Authorization").nextElement());
    }

    @Test
    void unaEscrituraConCookieYOrigenPermitidoPasa() throws Exception {
        AtomicReference<HttpServletRequest> visto = new AtomicReference<>();
        correr(peticion("POST", FRONT, "tok123"), visto);
        assertEquals("Bearer tok123", visto.get().getHeader("Authorization"));
    }

    @Test
    void unaEscrituraConCookieYOrigenAjenoOSinOrigenSeRechaza() throws Exception {
        for (String origen : new String[] { "https://malo.com", null }) {
            AtomicReference<HttpServletRequest> visto = new AtomicReference<>();
            MockHttpServletResponse resp = correr(peticion("DELETE", origen, "tok123"), visto);
            assertEquals(403, resp.getStatus(), String.valueOf(origen));
            assertNull(visto.get(), "no debe llegar al resto de la cadena");
        }
    }

    @Test
    void conCabeceraAuthorizationPropiaNoSeTocaNiSeExigeOrigen() throws Exception {
        MockHttpServletRequest req = peticion("POST", null, "tokCookie");
        req.addHeader("Authorization", "Bearer tokHeader");
        AtomicReference<HttpServletRequest> visto = new AtomicReference<>();
        MockHttpServletResponse resp = correr(req, visto);
        assertEquals(200, resp.getStatus());
        assertEquals("Bearer tokHeader", visto.get().getHeader("Authorization"));
    }

    @Test
    void sinCookieNiCabeceraSigueSinAutenticar() throws Exception {
        AtomicReference<HttpServletRequest> visto = new AtomicReference<>();
        correr(peticion("POST", null, null), visto);
        assertNull(visto.get().getHeader("Authorization"));
    }

    @Test
    void laCookieEsHttpOnlySecureYStrict() {
        SesionCookie c = new SesionCookie(true, "Strict", "", true);
        String h = c.emitir(SesionCookie.SESION, "abc", 60_000);
        assertTrue(h.contains("HttpOnly") && h.contains("Secure") && h.contains("SameSite=Strict") && h.contains("Path=/api"), h);
        assertTrue(h.startsWith("cm_sesion=abc"), h);
        assertTrue(c.borrar(SesionCookie.SESION).contains("Max-Age=0"));
    }
}
