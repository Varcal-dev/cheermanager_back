package com.varcal.cheermanager.Controller.Costos;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import com.varcal.cheermanager.Service.Costos.CostoFacturaService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Reparto de una factura entre centros de costo: se ve con ver_factura y se corrige con gestionar_centros_costo. */
@RestController
@RequestMapping("/api/facturas/{id}/centros-costo")
public class FacturaCentroCostoController {

    private final CostoFacturaService service;

    public FacturaCentroCostoController(CostoFacturaService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_factura")
    public CentroCostoService.Reparto reparto(@PathVariable Integer id) {
        return service.reparto(id);
    }

    @PutMapping
    @RequiresPermission("gestionar_centros_costo")
    public CentroCostoService.Reparto repartir(@PathVariable Integer id, @RequestBody List<CentroCostoService.LineaRequest> lineas) {
        return service.repartir(id, lineas);
    }
}
