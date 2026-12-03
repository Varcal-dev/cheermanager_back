package com.varcal.cheermanager.Controller.Gastos;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.varcal.cheermanager.Models.Gastos.Soporte;
import com.varcal.cheermanager.Service.Gastos.SoporteService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Soportes: ver_soportes (listar/descargar), subir_soportes, retirar_soportes. La descarga es solo autenticada y por club. */
@RestController
@RequestMapping("/api/soportes")
public class SoporteController {

    public record Retiro(String motivo) {
    }

    private final SoporteService service;

    public SoporteController(SoporteService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_soportes")
    public List<Soporte> listar(@RequestParam String tipo, @RequestParam Integer entidadId) {
        return service.listar(tipo, entidadId);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiresPermission("subir_soportes")
    public Soporte subir(@RequestParam String tipo, @RequestParam Integer entidadId, @RequestParam("archivo") MultipartFile archivo) {
        return service.subir(tipo, entidadId, archivo);
    }

    @GetMapping("/{id}/descargar")
    @RequiresPermission("ver_soportes")
    public ResponseEntity<byte[]> descargar(@PathVariable Integer id) {
        SoporteService.Descarga d = service.descargar(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.soporte().getTipoMime()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(d.soporte().getNombreOriginal(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(d.contenido());
    }

    @PostMapping("/{id}/retirar")
    @RequiresPermission("retirar_soportes")
    public Soporte retirar(@PathVariable Integer id, @RequestBody Retiro req) {
        return service.retirar(id, req == null ? null : req.motivo());
    }
}
