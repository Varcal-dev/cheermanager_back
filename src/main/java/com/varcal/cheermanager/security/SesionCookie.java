package com.varcal.cheermanager.security;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * La sesion en una cookie HttpOnly: el JavaScript de la pagina no puede leer el token (un XSS ya no se lo lleva).
 *
 * - {@code cm_sesion}: el token de la sesion. Path=/api, HttpOnly, Secure, SameSite=Strict (el front y la API comparten
 *   dominio padre, asi que el navegador la envia en sus llamadas pero no en las de otros sitios).
 * - {@code cm_plataforma}: solo mientras el superadmin esta en modo soporte: guarda su sesion de plataforma para volver.
 *
 * El Bearer en la cabecera Authorization sigue funcionando (clientes que no son navegador y la transicion del front).
 */
@Component
public class SesionCookie {

    public static final String SESION = "cm_sesion";
    public static final String PLATAFORMA = "cm_plataforma";
    private static final String RUTA = "/api";

    private final boolean secure;
    private final String sameSite;
    private final String dominio;
    private final boolean tokenEnCuerpo;

    public SesionCookie(
            @Value("${app.seguridad.cookie.secure:true}") boolean secure,
            @Value("${app.seguridad.cookie.same-site:Strict}") String sameSite,
            @Value("${app.seguridad.cookie.dominio:}") String dominio,
            @Value("${app.seguridad.token-en-cuerpo:false}") boolean tokenEnCuerpo) {
        this.secure = secure;
        this.sameSite = sameSite;
        this.dominio = dominio == null ? "" : dominio.trim();
        this.tokenEnCuerpo = tokenEnCuerpo;
    }

    /** true = login/refresh siguen devolviendo el token tambien en el JSON (transicion). Luego se apaga. */
    public boolean tokenEnCuerpo() {
        return tokenEnCuerpo;
    }

    /** Valor de la cabecera Set-Cookie que guarda {@code token} durante {@code vidaMs}. */
    public String emitir(String nombre, String token, long vidaMs) {
        return base(nombre, token).maxAge(Duration.ofMillis(Math.max(0, vidaMs))).build().toString();
    }

    /** Valor de la cabecera Set-Cookie que borra la cookie. */
    public String borrar(String nombre) {
        return base(nombre, "").maxAge(Duration.ZERO).build().toString();
    }

    private ResponseCookie.ResponseCookieBuilder base(String nombre, String valor) {
        ResponseCookie.ResponseCookieBuilder b = ResponseCookie.from(nombre, valor)
                .httpOnly(true).secure(secure).sameSite(sameSite).path(RUTA);
        if (!dominio.isEmpty()) {
            b.domain(dominio);
        }
        return b;
    }
}
