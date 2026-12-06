package com.varcal.cheermanager.Controller.Persona;

import java.time.LocalDate;
import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Persona.VinculoPersonalService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Vinculos del personal (F3 3.1): datos personales y valores pactados, con permisos propios. */
@RestController
@RequestMapping("/api/vinculos-personal")
public class VinculoPersonalController {

    private final VinculoPersonalService service;

    public VinculoPersonalController(VinculoPersonalService service) {
        this.service = service;
    }

    public record CambioRequest(Integer terceroId, Boolean quitarTercero, LocalDate vigenteHasta, Boolean quitarFin, String descripcion) {
    }

    @GetMapping
    @RequiresPermission("ver_vinculos_personal")
    public List<VinculoPersonalService.Vinculo> listar(@RequestParam(required = false) Integer entrenadorId) {
        return service.listar(entrenadorId);
    }

    @PostMapping
    @RequiresPermission("gestionar_vinculos_personal")
    public VinculoPersonalService.Vinculo crear(@RequestBody VinculoPersonalService.Solicitud s) {
        return service.crear(s);
    }

    @PutMapping("/{id}")
    @RequiresPermission("gestionar_vinculos_personal")
    public VinculoPersonalService.Vinculo cambiar(@PathVariable Integer id, @RequestBody CambioRequest r) {
        return service.cambiar(id, new VinculoPersonalService.Cambio(r.terceroId(), Boolean.TRUE.equals(r.quitarTercero()),
                r.vigenteHasta(), Boolean.TRUE.equals(r.quitarFin()), r.descripcion()));
    }

    @PostMapping("/{id}/anular")
    @RequiresPermission("gestionar_vinculos_personal")
    public VinculoPersonalService.Vinculo anular(@PathVariable Integer id) {
        return service.anular(id);
    }
}
