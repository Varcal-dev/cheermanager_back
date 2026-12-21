package com.varcal.cheermanager.Controller.Auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import java.util.Date;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Service.Auth.AuthService;
import com.varcal.cheermanager.Service.Funcionalidad.LogAccesoService;
import com.varcal.cheermanager.Utils.SinPermisoEspecifico;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.security.JwtUtil;
import com.varcal.cheermanager.security.SesionCookie;
import com.varcal.cheermanager.security.TokenBlacklistService;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api")
@SinPermisoEspecifico("Endpoints de autenticacion: publicos o solo requieren sesion")
public class AuthController {

    @Autowired
    private AuthService authService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private TokenBlacklistService tokenBlacklistService;

    @Autowired
    private LogAccesoService logAccesoService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TenantLookupRepository tenantLookup;

    @Autowired
    private ClubRepository clubRepository;

    @Autowired
    private SesionCookie sesionCookie;

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private static final String MENSAJE_CREDENCIALES = "Correo o contrasena incorrectos. Si fallaste varias veces, "
            + "la cuenta puede estar bloqueada unos minutos.";

    /** Respuesta con la sesion nueva: cookie HttpOnly y, mientras dure la transicion, tambien el token en el JSON. */
    private ResponseEntity<Object> conSesion(String token, Map<String, Object> extra) {
        Date exp = jwtUtil.getClaims(token).getExpiration();
        java.util.LinkedHashMap<String, Object> cuerpo = new java.util.LinkedHashMap<>();
        cuerpo.put("success", true);
        if (sesionCookie.tokenEnCuerpo()) {
            cuerpo.put("token", token);
        }
        cuerpo.put("expiraEn", exp.getTime());
        cuerpo.putAll(extra);
        long vida = exp.getTime() - System.currentTimeMillis();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sesionCookie.emitir(SesionCookie.SESION, token, vida))
                .body(cuerpo);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest loginRequest, HttpServletRequest request) {
        String ip = com.varcal.cheermanager.security.ClienteIp.de(request);
        String email = loginRequest.getEmail();

        // 1) En que club esta este correo (consulta sin filtro de club, solo devuelve el id).
        //    Si el club esta suspendido se trata igual que un correo inexistente.
        Integer clubId = tenantLookup.clubIdPorEmail(email)
                .filter(clubRepository::existsByIdAndActivoTrue).orElse(null);

        if (clubId == null) {
            authService.credencialesInvalidasSinClub(loginRequest.getPassword());
            log.warn("Login fallido (correo sin club activo) desde {}", ip);
            return ResponseEntity.status(401).body(Map.of("success", false, "message", MENSAJE_CREDENCIALES));
        }

        // 2) Todo lo demas corre con el tenant de ese club.
        return TenantContext.<ResponseEntity<?>>runAs(clubId, () -> {
            AuthService.LoginResult result = authService.authenticate(email, loginRequest.getPassword());
            Usuario usuario = userRepository.findByEmail(email.trim()).orElse(null);

            if (!result.isSuccess()) {
                String code = result.getErrorCode();
                String accionLog = "account_locked".equals(code) ? "CUENTA_BLOQUEADA" : "LOGIN_FALLIDO";
                logAccesoService.registrarAcceso(usuario, email, accionLog, ip, code);

                // Misma respuesta para clave incorrecta y cuenta bloqueada: si no, quien adivina una clave sabria que
                // acerto (la unica forma de ver "bloqueada" era acertarla). El motivo real queda en el log de acceso.
                return ResponseEntity.status(401).body(Map.of("success", false, "message", MENSAJE_CREDENCIALES));
            }

            logAccesoService.registrarAcceso(usuario, email, "LOGIN_EXITOSO", ip, null);
            return conSesion(result.getToken(), Map.of("requiereCambioPassword", result.isRequiereCambioPassword()));
        });
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            HttpServletRequest request) {
        String token = bearer(authorizationHeader);
        if (token == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Token no proporcionado"));
        }
        if (!jwtUtil.isTokenValid(token)) {
            return ResponseEntity.status(400).body(Map.of("success", false, "message", "Token invalido o expirado"));
        }

        Date expiration = jwtUtil.getClaims(token).getExpiration();
        tokenBlacklistService.blacklistToken(token, expiration);

        try {
            Long userId = jwtUtil.getUserId(token);
            Usuario usuario = userRepository.findById(userId).orElse(null);
            String email = usuario != null ? usuario.getEmail() : jwtUtil.getUserEmail(token);
            logAccesoService.registrarAcceso(usuario, email, "LOGOUT", com.varcal.cheermanager.security.ClienteIp.de(request), null);
        } catch (Exception e) {
            // El logout ya ocurrio; un fallo del log de auditoria no lo revierte.
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sesionCookie.borrar(SesionCookie.SESION))
                .header(HttpHeaders.SET_COOKIE, sesionCookie.borrar(SesionCookie.PLATAFORMA))
                .body(Map.of("success", true, "message", "Logout exitoso"));
    }

    @PostMapping("/refresh-token")
    public ResponseEntity<?> refreshToken(@RequestHeader(value = "Authorization", required = false) String authorizationHeader) {
        String token = bearer(authorizationHeader);
        if (token == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Token no proporcionado"));
        }
        if (tokenBlacklistService.isBlacklisted(token) || !jwtUtil.isTokenValid(token)) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Token invalido o expirado"));
        }

        // La sesion de soporte (superadmin dentro de un club) dura una hora y NO se renueva: renovarla emitiria un token
        // normal del administrador, con el permiso de aceptar terminos que la plataforma no debe tener.
        if (jwtUtil.esTokenSoporte(token)) {
            return ResponseEntity.status(403).body(Map.of("success", false,
                    "message", "La sesion de soporte no se renueva: vuelve a entrar desde Plataforma"));
        }

        // Vida maxima absoluta de la sesion (S-2): renovar no la extiende. Pasado el tope hay que iniciar sesion de nuevo.
        if (jwtUtil.sesionAgotada(token)) {
            return ResponseEntity.status(401).body(Map.of("success", false,
                    "message", "La sesion supero el tiempo maximo permitido: inicia sesion de nuevo"));
        }

        // Sin club en contexto = el filtro no dio por buena la sesion (usuario inactivo o sesiones cerradas por cambio de clave).
        if (!TenantContext.isSet()) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Token invalido o expirado"));
        }
        Long userId = jwtUtil.getUserId(token);
        // Se re-valida al usuario y se recalculan sus permisos (antes se copiaban los del token viejo).
        return authService.refrescarToken(userId, jwtUtil.getSesionInicio(token))
                .map(newToken -> {
                    // El token anterior queda invalidado.
                    tokenBlacklistService.blacklistToken(token, jwtUtil.getClaims(token).getExpiration());
                    return conSesion(newToken, Map.of());
                })
                .orElseGet(() -> ResponseEntity.status(401)
                        .<Object>body(Map.of("success", false, "message", "Usuario no disponible")));
    }

    /** Siempre responde igual, exista o no el correo, y nunca devuelve el token. */
    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        if (request.getEmail() == null || request.getEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Email es requerido"));
        }
        // Se resuelve el club del correo; si no existe/esta suspendido no se hace nada (misma respuesta).
        tenantLookup.clubIdPorEmail(request.getEmail())
                .filter(clubRepository::existsByIdAndActivoTrue)
                .ifPresent(clubId -> TenantContext.runAs(clubId, () -> authService.forgotPassword(request.getEmail())));
        return ResponseEntity.ok(Map.of("success", true,
                "message", "Si el correo esta registrado, recibiras instrucciones para restablecer tu contrasena."));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        if (request.getToken() == null || request.getToken().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Token es requerido"));
        }
        if (request.getNewPassword() == null || request.getNewPassword().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Nueva contrasena es requerida"));
        }

        Integer clubId = tenantLookup.clubIdPorTokenReset(AuthService.sha256(request.getToken()))
                .filter(clubRepository::existsByIdAndActivoTrue).orElse(null);
        if (clubId == null) {
            return ResponseEntity.status(400).body(Map.of("success", false,
                    "message", "El enlace de recuperacion es invalido o expiro"));
        }
        AuthService.PasswordResetResult result = TenantContext.runAs(clubId,
                () -> authService.resetPassword(request.getToken(), request.getNewPassword()));
        if (!result.isSuccess()) {
            if ("weak_password".equals(result.getErrorCode())) {
                return ResponseEntity.badRequest().body(Map.of("success", false,
                        "message", "La contrasena debe tener al menos 8 caracteres"));
            }
            if ("same_password".equals(result.getErrorCode())) {
                return ResponseEntity.badRequest().body(Map.of("success", false,
                        "message", "La nueva contrasena debe ser distinta de la actual"));
            }
            return ResponseEntity.status(400).body(Map.of("success", false,
                    "message", "El enlace de recuperacion es invalido o expiro"));
        }
        return ResponseEntity.ok(Map.of("success", true, "message", "Contrasena restablecida correctamente"));
    }

    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @Valid @RequestBody ChangePasswordRequest request) {

        String token = bearer(authorizationHeader);
        if (token == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Token no proporcionado"));
        }
        if (tokenBlacklistService.isBlacklisted(token) || !jwtUtil.isTokenValid(token)) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Token invalido o expirado"));
        }
        if (request.getCurrentPassword() == null || request.getCurrentPassword().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Contrasena actual es requerida"));
        }
        if (request.getNewPassword() == null || request.getNewPassword().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Nueva contrasena es requerida"));
        }

        AuthService.PasswordChangeResult result = authService.changePassword(
                jwtUtil.getUserId(token), request.getCurrentPassword(), request.getNewPassword());
        if (!result.isSuccess()) {
            switch (result.getErrorCode()) {
                case "current_password_incorrect":
                    return ResponseEntity.status(401).body(Map.of("success", false, "message", "Contrasena actual incorrecta"));
                case "weak_password":
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "La contrasena debe tener al menos 8 caracteres"));
                case "same_password":
                    return ResponseEntity.badRequest().body(Map.of("success", false,
                            "message", "La nueva contrasena debe ser distinta de la actual"));
                case "user_not_found":
                    return ResponseEntity.status(404).body(Map.of("success", false, "message", "Usuario no encontrado"));
                default:
                    return ResponseEntity.status(500).body(Map.of("success", false, "message", "Error al cambiar contrasena"));
            }
        }
        // Las demas sesiones de este usuario se cerraron al cambiar la clave: esta se renueva con una sesion nueva.
        Date sesionInicio = new Date();
        return authService.refrescarToken(jwtUtil.getUserId(token), sesionInicio)
                .map(nuevo -> {
                    tokenBlacklistService.blacklistToken(token, jwtUtil.getClaims(token).getExpiration());
                    return conSesion(nuevo, Map.of("message", "Contrasena cambiada correctamente"));
                })
                .orElseGet(() -> ResponseEntity.ok().<Object>body(
                        Map.of("success", true, "message", "Contrasena cambiada correctamente")));
    }

    /**
     * Sale del modo soporte: revoca el token de soporte y restaura la sesion de plataforma del superadmin (guardada en la
     * cookie cm_plataforma al entrar). Si no hay sesion de plataforma que restaurar, cierra la sesion.
     */
    @PostMapping("/soporte/volver")
    public ResponseEntity<?> volverDeSoporte(
            @RequestHeader(value = "Authorization", required = false) String authorizationHeader,
            @CookieValue(value = SesionCookie.PLATAFORMA, required = false) String plataforma) {
        String token = bearer(authorizationHeader);
        if (token == null || tokenBlacklistService.isBlacklisted(token) || !jwtUtil.isTokenValid(token)
                || !jwtUtil.esTokenSoporte(token)) {
            return ResponseEntity.status(400).body(Map.of("success", false, "message", "No hay una sesion de soporte activa"));
        }
        tokenBlacklistService.blacklistToken(token, jwtUtil.getClaims(token).getExpiration());

        boolean restaurable = plataforma != null && !plataforma.isBlank()
                && !tokenBlacklistService.isBlacklisted(plataforma) && jwtUtil.isTokenValid(plataforma);
        if (!restaurable) {
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, sesionCookie.borrar(SesionCookie.SESION))
                    .header(HttpHeaders.SET_COOKIE, sesionCookie.borrar(SesionCookie.PLATAFORMA))
                    .body(Map.of("success", true, "restaurada", false));
        }
        Date exp = jwtUtil.getClaims(plataforma).getExpiration();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sesionCookie.emitir(SesionCookie.SESION, plataforma,
                        exp.getTime() - System.currentTimeMillis()))
                .header(HttpHeaders.SET_COOKIE, sesionCookie.borrar(SesionCookie.PLATAFORMA))
                .body(Map.of("success", true, "restaurada", true, "expiraEn", exp.getTime()));
    }

    private static String bearer(String header) {
        return (header != null && header.startsWith("Bearer ")) ? header.substring(7) : null;
    }

    // Request classes
    public static class LoginRequest {
        @NotBlank(message = "El correo es obligatorio")
        @Size(max = 255, message = "El correo no puede superar 255 caracteres")
        private String email;
        @NotEmpty(message = "La contraseña es obligatoria")
        @Size(max = 255, message = "La contraseña no puede superar 255 caracteres")
        private String password;
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }

    public static class ForgotPasswordRequest {
        @Size(max = 255, message = "El correo no puede superar 255 caracteres")
        private String email;
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
    }

    public static class ResetPasswordRequest {
        @Size(max = 255, message = "El token no puede superar 255 caracteres")
        private String token;
        @Size(max = 72, message = "La contraseña no puede superar 72 caracteres")
        private String newPassword;
        public String getToken() { return token; }
        public void setToken(String token) { this.token = token; }
        public String getNewPassword() { return newPassword; }
        public void setNewPassword(String newPassword) { this.newPassword = newPassword; }
    }

    public static class ChangePasswordRequest {
        @Size(max = 255, message = "La contraseña actual no puede superar 255 caracteres")
        private String currentPassword;
        @Size(max = 72, message = "La contraseña no puede superar 72 caracteres")
        private String newPassword;
        public String getCurrentPassword() { return currentPassword; }
        public void setCurrentPassword(String currentPassword) { this.currentPassword = currentPassword; }
        public String getNewPassword() { return newPassword; }
        public void setNewPassword(String newPassword) { this.newPassword = newPassword; }
    }
}