package com.varcal.cheermanager.Controller.Costos;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Centros de costo: se listan con ver_gastos (para repartir) y se gestionan con gestionar_centros_costo. */
@RestController
@RequestMapping("/api/centros-costo")
public class CentroCostoController {

    private final CentroCostoService service;

    public CentroCostoController(CentroCostoService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_gastos")
    public List<CentroCostoService.CentroDTO> listar() {
        return service.listar();
    }

    @PostMapping
    @RequiresPermission("gestionar_centros_costo")
    public CentroCostoService.CentroDTO crear(@RequestBody CentroCostoService.CentroRequest req) {
        return service.crear(req);
    }

    @PutMapping("/{id}")
    @RequiresPermission("gestionar_centros_costo")
    public CentroCostoService.CentroDTO actualizar(@PathVariable Integer id, @RequestBody CentroCostoService.CentroRequest req) {
        return service.actualizar(id, req);
    }
}
