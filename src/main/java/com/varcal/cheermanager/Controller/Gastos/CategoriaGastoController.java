package com.varcal.cheermanager.Controller.Gastos;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Service.Gastos.CategoriaGastoService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Categorias de gasto: se listan con ver_tesoreria; se gestionan con gestionar_categorias. */
@RestController
@RequestMapping("/api/categorias-gasto")
public class CategoriaGastoController {

    private final CategoriaGastoService service;

    public CategoriaGastoController(CategoriaGastoService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_tesoreria")
    public List<CategoriaGasto> listar() {
        return service.listar();
    }

    @PostMapping
    @RequiresPermission("gestionar_categorias")
    public CategoriaGasto crear(@RequestBody CategoriaGastoService.CategoriaRequest req) {
        return service.crear(req);
    }

    @PutMapping("/{id}")
    @RequiresPermission("gestionar_categorias")
    public CategoriaGasto actualizar(@PathVariable Integer id, @RequestBody CategoriaGastoService.CategoriaRequest req) {
        return service.actualizar(id, req);
    }

    public record CodigoRequest(String codigoContable) {
    }

    /** El contador asigna el codigo contable sin poder tocar nombre ni jerarquia. */
    @PatchMapping("/{id}/codigo-contable")
    @RequiresPermission("editar_codigo_contable")
    public CategoriaGasto codigoContable(@PathVariable Integer id, @RequestBody CodigoRequest req) {
        return service.actualizarCodigoContable(id, req == null ? null : req.codigoContable());
    }
}
