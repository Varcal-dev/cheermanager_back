package com.varcal.cheermanager.security;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.varcal.cheermanager.Models.Clubes.Club;
import com.varcal.cheermanager.Models.Clubes.VigenciaSuscripcion;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Legal.LegalService;
import com.varcal.cheermanager.Service.Auth.UsuarioService;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;
import com.varcal.cheermanager.Service.Clubes.FuncionesService;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Tenant.TenantContext;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Autentica con el JWT y fija el CLUB de la peticion (TenantContext) desde el claim "clubId".
 * Rechaza (queda sin autenticar) si: token en lista negra/invalido, token sin clubId (anterior a la
 * Fase 1), club suspendido, o el usuario ya no existe/esta inactivo DENTRO de ese club.
 * El TenantContext SIEMPRE se limpia al terminar (los hilos del servidor se reutilizan).
 *
 * Suscripcion (V11): si la suscripcion del club esta vencida (o cancelada) el club queda en SOLO LECTURA:
 * las peticiones GET/HEAD/OPTIONS pasan, y las que modifican datos (POST/PUT/PATCH/DELETE) reciben 402
 * con un mensaje legible. Quedan exentas las de sesion y las notificaciones del portal.
 *
 * Clave pendiente de cambio (temporal o asignada por un administrador): mientras el usuario no la cambie, TODA peticion
 * (tambien las consultas) recibe 403 con code CAMBIO_PASSWORD_REQUERIDO, salvo la lista de permitidas.
 */
@Component
public class JwtTokenFilter extends OncePerRequestFilter {

    /** Rutas que siguen funcionando con la suscripcion vencida (cerrar sesion, renovar sesion, cambiar clave, avisos). */
    private static final List<String> RUTAS_EXENTAS = List.of(
            "/api/logout", "/api/refresh-token", "/api/change-password", "/api/portal/notificaciones", "/api/legal",
            "/api/soporte/volver",
            // Un club vencido (solo lectura) tiene que poder pagar su suscripcion (PAG-1).
            "/api/suscripcion/pagar");

    /**
     * Lo unico que puede usar quien tiene pendiente cambiar su clave: cambiarla, entrar y salir, y lo que la aplicacion
     * pide para pintar esa pantalla. Coincidencia EXACTA de metodo y ruta: lo que no este aqui (incluida una ruta
     * escrita de forma rara) queda bloqueado.
     */
    private static final Set<String> PERMITIDAS_CON_CLAVE_PENDIENTE = Set.of(
            "POST /api/login", "POST /api/logout", "POST /api/refresh-token", "POST /api/change-password", "POST /api/soporte/volver",
            "POST /api/forgot-password", "POST /api/reset-password",
            "GET /api/usuario/me", "GET /api/usuario/permisos", "GET /api/suscripcion", "GET /api/suscripcion/funciones",
            "GET /api/legal/estado");

    static final String MENSAJE_CAMBIO_CLAVE = "Debes cambiar tu contraseña antes de continuar.";

    static final String MENSAJE_LEGAL_PENDIENTE = "Tu club aún no ha aceptado los Términos y Condiciones y la Política "
            + "de Tratamiento de Datos vigentes. El administrador del club debe aceptarlos para poder crear o modificar datos.";

    static final String MENSAJE_SOLO_LECTURA = "La suscripción de tu club está vencida: puedes consultar la información, "
            + "pero no crear ni modificar datos. Contacta a CheerManager para renovarla.";

    static final String MENSAJE_FUNCION_SOLO_LECTURA = "Esta función ya no está en el plan de tu club: puedes consultarla y "
            + "descargar tus datos, pero no crear ni editar. Disponible en solo lectura hasta el ";
    static final String MENSAJE_FUNCION_NO_INCLUIDA = "Esta función no está incluida en el plan de tu club. "
            + "Contacta a CheerManager para ampliar tu plan.";

    private final JwtUtil jwtUtil;
    private final TokenBlacklistService tokenBlacklistService;
    private final UsuarioService usuarioService;
    private final ClubRepository clubRepository;
    private final LegalService legalService;
    private final FuncionesService funcionesService;

    public JwtTokenFilter(JwtUtil jwtUtil, TokenBlacklistService tokenBlacklistService,
            UsuarioService usuarioService, ClubRepository clubRepository, LegalService legalService,
            FuncionesService funcionesService) {
        this.legalService = legalService;
        this.funcionesService = funcionesService;
        this.jwtUtil = jwtUtil;
        this.tokenBlacklistService = tokenBlacklistService;
        this.usuarioService = usuarioService;
        this.clubRepository = clubRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            Sesion sesion = autenticar(request);
            // La sesion de soporte no es del duenno de la cuenta: el superadmin no tiene que cambiarle la clave.
            if (sesion != null && !sesion.soporte() && !permitidaConClavePendiente(request)
                    && usuarioService.debeCambiarClave(sesion.usuarioId())) {
                response.setStatus(403);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"status\":403,\"code\":\"CAMBIO_PASSWORD_REQUERIDO\",\"message\":\""
                        + MENSAJE_CAMBIO_CLAVE + "\"}");
                return;
            }
            boolean soloLectura = sesion != null && sesion.soloLectura();
            if (soloLectura && esEscritura(request) && !esRutaExenta(request)) {
                response.setStatus(402);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"status\":402,\"message\":\""
                        + MENSAJE_SOLO_LECTURA + "\"}");
                return;
            }
            if (TenantContext.isSet() && !esRutaExenta(request)) {
                // S1b: la funcion pertenece a un plan que el club no tiene (V39). Se frena aqui, sin importar el rol.
                var regla = FuncionesService.reglaDe(request.getRequestURI(), request.getMethod());
                if (regla.isPresent()) {
                    var h = funcionesService.habilitadas(TenantContext.get());
                    var estado = h.estado(regla.get().funcion(), SuscripcionService.hoy());
                    boolean frenar = estado == FuncionesService.Estado.BLOQUEADA
                            || (estado == FuncionesService.Estado.SOLO_LECTURA && esEscritura(request));
                    if (frenar) {
                        boolean soloLectura1 = estado == FuncionesService.Estado.SOLO_LECTURA;
                        response.setStatus(403);
                        response.setContentType("application/json;charset=UTF-8");
                        String mensaje = soloLectura1
                                ? MENSAJE_FUNCION_SOLO_LECTURA + h.transiciones().get(regla.get().funcion()).soloLecturaHasta() + "."
                                : MENSAJE_FUNCION_NO_INCLUIDA;
                        response.getWriter().write("{\"success\":false,\"status\":403,\"code\":\""
                                + (soloLectura1 ? "FUNCION_SOLO_LECTURA" : "FUNCION_NO_INCLUIDA") + "\",\"funcion\":\""
                                + regla.get().funcion() + "\",\"message\":\"" + mensaje + "\"}");
                        return;
                    }
                }
            }
            if (esEscritura(request) && !esRutaExenta(request) && legalPendiente()) {
                response.setStatus(428);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"status\":428,\"message\":\""
                        + MENSAJE_LEGAL_PENDIENTE + "\"}");
                return;
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            SecurityContextHolder.clearContext();
        }
    }

    /** Lo que doFilterInternal necesita saber de una peticion autenticada. */
    private record Sesion(int usuarioId, boolean soloLectura, boolean soporte) {
    }

    /** @return la sesion si la peticion quedo autenticada (con el club fijado), o null. */
    private Sesion autenticar(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authHeader.substring(7);
        if (tokenBlacklistService.isBlacklisted(token) || !jwtUtil.isTokenValid(token)) {
            return null;
        }

        Claims claims = jwtUtil.getClaims(token);
        Long id = jwtUtil.getUserId(token);
        Integer clubId = jwtUtil.getClubId(token);
        if (clubId == null) {
            return null; // token viejo
        }
        // Se lee ANTES de fijar el club: la tabla clubes es global (no lleva tenant).
        Optional<Club> club = clubRepository.findById(clubId);
        if (club.isEmpty() || !Boolean.TRUE.equals(club.get().getActivo())) {
            return null; // club inexistente o suspendido
        }
        boolean soloLectura = VigenciaSuscripcion.de(club.get(), SuscripcionService.hoy()).soloLectura();

        TenantContext.set(clubId);
        // Con el club ya fijado, la busqueda esta filtrada por club: un token con un clubId que no
        // corresponde al usuario simplemente no lo encuentra. (@SQLRestriction filtra inactivos.)
        // Existe y esta activo = hay permisos vigentes (cache de 30 s; el interceptor reutiliza este mismo dato).
        if (usuarioService.permisosVigentes(id.intValue()).isEmpty()) {
            TenantContext.clear();
            return null;
        }

        // Sesiones cerradas (cambio o restablecimiento de clave): el token es anterior al cierre. La fecha de emision del
        // token va en segundos, asi que se compara a segundos: un token emitido en el mismo segundo del cambio SI vale.
        long desde = usuarioService.sesionesDesdeMs(id.intValue());
        if (desde > 0 && claims.getIssuedAt() != null && claims.getIssuedAt().getTime() < (desde / 1000) * 1000) {
            TenantContext.clear();
            return null;
        }

        String email = claims.getSubject();
        @SuppressWarnings("unchecked")
        List<String> permisos = (List<String>) claims.get("permisos");
        List<SimpleGrantedAuthority> authorities = permisos != null
                ? permisos.stream().map(SimpleGrantedAuthority::new).collect(Collectors.toList())
                : List.of();

        User userDetails = new User(email, "", authorities);
        UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(userDetails, token, authorities);
        boolean soporte = jwtUtil.esTokenSoporte(token);
        java.util.Map<String, Object> detalles = new java.util.HashMap<>();
        detalles.put("userId", id);
        detalles.put("clubId", clubId);
        detalles.put("token", token);
        detalles.put("soporte", soporte);
        if (soporte) {
            // Quien de la plataforma esta detras de esta sesion: la auditoria lo anota en cada cambio.
            Object por = claims.get("soportePor");
            if (por instanceof String s && !s.isBlank()) detalles.put("soportePor", s);
        }
        detalles.put("requestDetails", new WebAuthenticationDetailsSource().buildDetails(request));
        authToken.setDetails(detalles);
        SecurityContextHolder.getContext().setAuthentication(authToken);
        return new Sesion(id.intValue(), soloLectura, soporte);
    }

    private static boolean permitidaConClavePendiente(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String ctx = request.getContextPath();
        String ruta = ctx != null && !ctx.isEmpty() && uri.startsWith(ctx) ? uri.substring(ctx.length()) : uri;
        // Las rutas publicas y la comprobacion de salud no dependen de quien sea el usuario.
        return ruta.startsWith("/api/public/") || ruta.equals("/actuator/health") || ruta.startsWith("/actuator/health/")
                || PERMITIDAS_CON_CLAVE_PENDIENTE.contains(request.getMethod() + " " + ruta);
    }

    /**
     * Bloque legal (L1): un club real (no la plataforma) sin aceptar la version vigente de terminos y politica
     * no puede escribir datos. Solo aplica a peticiones ya autenticadas (con club fijado).
     */
    private boolean legalPendiente() {
        if (!TenantContext.isSet() || TenantContext.get() == Club.PLATAFORMA_ID) {
            return false;
        }
        return !legalService.clubAlDia();
    }

    private static boolean esEscritura(HttpServletRequest request) {
        String m = request.getMethod();
        return "POST".equalsIgnoreCase(m) || "PUT".equalsIgnoreCase(m)
                || "PATCH".equalsIgnoreCase(m) || "DELETE".equalsIgnoreCase(m);
    }

    private static boolean esRutaExenta(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return RUTAS_EXENTAS.stream().anyMatch(uri::startsWith);
    }
}
