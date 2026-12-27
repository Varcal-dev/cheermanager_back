package com.varcal.cheermanager.Controller.Evaluaciones;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Evaluaciones.TryoutCandidatoService;
import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Tryouts como prueba de ingreso: candidatos (interesados) evaluados con una plantilla. */
@RestController
@RequestMapping("/api/tryouts")
public class TryoutCandidatoController {

    public record Nuevo(Integer interesadoId, LocalDate fecha) {
    }

    public record Puntajes(List<TryoutCandidatoService.PuntajeEntrada> puntajes) {
    }

    public record Decision(String decision, String nota) {
    }

    private final TryoutCandidatoService service;

    public TryoutCandidatoController(TryoutCandidatoService service) {
        this.service = service;
    }

    @GetMapping("/{plantillaId}/candidatos")
    @RequiresPermission("ver_evaluacion")
    public ResponseEntity<?> listar(@PathVariable Integer plantillaId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        return ejecutar(() -> service.listar(plantillaId, fecha));
    }

    @PostMapping("/{plantillaId}/candidatos")
    @RequiresPermission("crear_evaluacion")
    public ResponseEntity<?> agregar(@PathVariable Integer plantillaId, @RequestBody Nuevo body) {
        return ejecutar(() -> Map.of("id", service.agregar(plantillaId, body.interesadoId(), body.fecha()).getId()));
    }

    @PutMapping("/candidatos/{id}/puntajes")
    @RequiresPermission("modificar_evaluacion")
    public ResponseEntity<?> puntajes(@PathVariable Integer id, @RequestBody Puntajes body) {
        return ejecutar(() -> {
            service.guardarPuntajes(id, body.puntajes());
            return Map.of("ok", true);
        });
    }

    @PostMapping("/candidatos/{id}/decision")
    @RequiresPermission("modificar_evaluacion")
    public ResponseEntity<?> decidir(@PathVariable Integer id, @RequestBody Decision body) {
        return ejecutar(() -> Map.of("decision", service.decidir(id, body.decision(), body.nota()).getDecision()));
    }

    @DeleteMapping("/candidatos/{id}")
    @RequiresPermission("eliminar_evaluacion")
    public ResponseEntity<?> quitar(@PathVariable Integer id) {
        return ejecutar(() -> {
            service.quitar(id);
            return Map.of("ok", true);
        });
    }

    private ResponseEntity<?> ejecutar(java.util.function.Supplier<Object> accion) {
        try {
            return ResponseEntity.ok(accion.get());
        } catch (RuntimeException e) {
            HttpStatus s = e instanceof IllegalArgumentException ? HttpStatus.BAD_REQUEST : HttpStatus.INTERNAL_SERVER_ERROR;
            return ResponseEntity.status(s).body(Map.of("message", ErrorPublico.de(e)));
        }
    }
}
