package com.varcal.cheermanager.Controller.Gastos;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.Gastos.TerceroService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Terceros: ver_terceros (consultar) y gestionar_terceros (crear, editar, activar/desactivar). Nunca se borran. */
@RestController
@RequestMapping("/api/terceros")
public class TerceroController {

    private final TerceroService service;

    public TerceroController(TerceroService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_terceros")
    public PaginaDTO<Tercero> listar(@RequestParam(required = false) String q, @RequestParam(required = false) String clase,
            @RequestParam(required = false) Boolean activo, @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "20") int tamano) {
        return service.listar(q, clase, activo, pagina, tamano);
    }

    @GetMapping("/{id}")
    @RequiresPermission("ver_terceros")
    public Tercero obtener(@PathVariable Integer id) {
        return service.obtener(id);
    }

    @PostMapping
    @RequiresPermission("gestionar_terceros")
    public Tercero crear(@RequestBody TerceroService.TerceroRequest req) {
        return service.crear(req);
    }

    @PutMapping("/{id}")
    @RequiresPermission("gestionar_terceros")
    public Tercero actualizar(@PathVariable Integer id, @RequestBody TerceroService.TerceroRequest req) {
        return service.actualizar(id, req);
    }
}
