package com.varcal.cheermanager.Controller.Clubes;

import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.Service.Clubes.InteresadoConversionService;
import com.varcal.cheermanager.Service.Clubes.InteresadoService;
import com.varcal.cheermanager.Service.Clubes.ClubPublicoService;
import com.varcal.cheermanager.Utils.RequiresPermission;
import com.varcal.cheermanager.Utils.SinPermisoEspecifico;

import jakarta.servlet.http.HttpServletRequest;

/** C6: pre-inscripcion publica (POST sin sesion, por slug del club) y su gestion por el club. */
@RestController
public class InteresadoController {

    private final InteresadoService service;
    private final ClubPublicoService publico;
    private final InteresadoConversionService conversion;

    public InteresadoController(InteresadoService service, ClubPublicoService publico, InteresadoConversionService conversion) {
        this.service = service;
        this.publico = publico;
        this.conversion = conversion;
    }

    @PostMapping("/api/public/clubes/{slug}/interesados")
    @SinPermisoEspecifico("endpoint publico del formulario de pre-inscripcion (abierto en SecurityConfig); valida, limita por IP y registra el consentimiento")
    public ResponseEntity<?> registrar(@PathVariable String slug, @RequestBody Map<String, Object> body, HttpServletRequest request) {
        try {
            service.registrarPublico(slug, body, ip(request));
            // Misma respuesta si se guardo o ya estaba: no revela quien ya se registro.
            return ResponseEntity.status(201).body(Map.of("ok", true));
        } catch (InteresadoService.TooManyRequests e) {
            return ResponseEntity.status(429).body(Map.of("message", ErrorPublico.de(e)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", ErrorPublico.de(e)));
        }
    }

    @GetMapping("/api/interesados")
    @RequiresPermission("ver_interesados")
    public InteresadoService.Resumen listar() {
        return service.listar();
    }

    /** Si el club aprobo aparecer en la pagina publica "Unete". */
    @GetMapping("/api/interesados/visibilidad")
    @RequiresPermission("ver_interesados")
    public Map<String, Boolean> visibilidad() {
        return Map.of("visible", publico.estaVisible());
    }

    public record VisibilidadDTO(@NotNull(message = "Indica si el club aparece en Unete") Boolean visible) {
    }

    /** Body: { "visible": true }. El club decide; por defecto no aparece. */
    @PutMapping("/api/interesados/visibilidad")
    @RequiresPermission("gestionar_interesados")
    public Map<String, Boolean> configurarVisibilidad(@Valid @RequestBody VisibilidadDTO body) {
        return Map.of("visible", publico.configurarVisibilidad(body.visible()));
    }

    /** Body: { "estado": "PRUEBA_AGENDADA", "grupoId": 3, "fechaPrueba": "2026-11-20", "notas": "..." } (todo opcional). */
    @PutMapping("/api/interesados/{id}")
    @RequiresPermission("gestionar_interesados")
    public ResponseEntity<?> actualizar(@PathVariable Integer id, @RequestBody InteresadoService.Actualizacion body) {
        try {
            return ResponseEntity.ok(service.actualizar(id, body));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", ErrorPublico.de(e)));
        }
    }

    /** Crea al deportista (y al acudiente si es menor) con los datos del interesado. Todo o nada. */
    @PostMapping("/api/interesados/{id}/convertir")
    @RequiresPermission("crear_deportista")
    public ResponseEntity<?> convertir(@PathVariable Integer id, @RequestBody InteresadoConversionService.Conversion body) {
        try {
            return ResponseEntity.status(201).body(conversion.convertir(id, body));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("message", ErrorPublico.de(e, "No se pudo convertir al interesado")));
        }
    }

    private static String ip(HttpServletRequest request) {
        return com.varcal.cheermanager.security.ClienteIp.de(request);
    }
}
