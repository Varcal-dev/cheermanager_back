package com.varcal.cheermanager.Controller.Gastos;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Gastos.GastoRecurrenteService;
import com.varcal.cheermanager.Service.Gastos.GastosRecurrentesJob;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Gastos recurrentes: se consultan con ver_gastos y se gestionan con registrar_gasto. */
@RestController
@RequestMapping("/api/gastos/recurrentes")
public class GastoRecurrenteController {

    private final GastoRecurrenteService service;
    private final GastosRecurrentesJob job;

    public GastoRecurrenteController(GastoRecurrenteService service, GastosRecurrentesJob job) {
        this.service = service;
        this.job = job;
    }

    @GetMapping
    @RequiresPermission("ver_gastos")
    public List<GastoRecurrenteService.RecurrenteDTO> listar() {
        return service.listar();
    }

    @PostMapping
    @RequiresPermission("registrar_gasto")
    public GastoRecurrenteService.RecurrenteDTO crear(@RequestBody GastoRecurrenteService.RecurrenteRequest req) {
        return service.crear(req);
    }

    @PutMapping("/{id}")
    @RequiresPermission("registrar_gasto")
    public GastoRecurrenteService.RecurrenteDTO actualizar(@PathVariable Integer id, @RequestBody GastoRecurrenteService.RecurrenteRequest req) {
        return service.actualizar(id, req);
    }

    /** Genera ahora lo que falte (el trabajo programado hace lo mismo cada dia). */
    @PostMapping("/generar")
    @RequiresPermission("registrar_gasto")
    public GastosRecurrentesJob.Resumen generar() {
        return job.generarClubActual(SuscripcionService.hoy());
    }
}
