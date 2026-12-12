package com.varcal.cheermanager.Controller.Clubes;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Service.Clubes.AdminPlanesService;
import com.varcal.cheermanager.Service.Clubes.HistorialTarifasService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/**
 * Administracion de planes comerciales (solo superadmin, gestionar_clubes): planes y precios, paquetes de
 * deportistas, funciones por plan, excepciones por club e historial de tarifas.
 */
@RestController
@RequestMapping("/api/planes-saas")
public class AdminPlanesController {

    public record ExcepcionRequest(Boolean habilitada, String motivo) {
    }

    public record FuncionRequest(boolean habilitada) {
    }

    private final AdminPlanesService servicio;
    private final HistorialTarifasService historial;

    public AdminPlanesController(AdminPlanesService servicio, HistorialTarifasService historial) {
        this.servicio = servicio;
        this.historial = historial;
    }

    @GetMapping
    @RequiresPermission("gestionar_clubes")
    public List<AdminPlanesService.PlanAdmin> planes() {
        return servicio.planes();
    }

    @PostMapping
    @RequiresPermission("gestionar_clubes")
    public ResponseEntity<List<AdminPlanesService.PlanAdmin>> crear(@RequestBody AdminPlanesService.PlanRequest req) {
        return ResponseEntity.status(201).body(servicio.crear(req));
    }

    @PutMapping("/{id}")
    @RequiresPermission("gestionar_clubes")
    public List<AdminPlanesService.PlanAdmin> actualizar(@PathVariable Integer id,
            @RequestBody AdminPlanesService.PlanRequest req) {
        return servicio.actualizar(id, req);
    }

    @PostMapping("/{id}/paquetes")
    @RequiresPermission("gestionar_clubes")
    public ResponseEntity<List<AdminPlanesService.PlanAdmin>> crearPaquete(@PathVariable Integer id,
            @RequestBody AdminPlanesService.PaqueteRequest req) {
        return ResponseEntity.status(201).body(servicio.crearPaquete(id, req));
    }

    @PutMapping("/paquetes/{paqueteId}")
    @RequiresPermission("gestionar_clubes")
    public List<AdminPlanesService.PlanAdmin> actualizarPaquete(@PathVariable Integer paqueteId,
            @RequestBody AdminPlanesService.PaqueteRequest req) {
        return servicio.actualizarPaquete(paqueteId, req);
    }

    @GetMapping("/funciones")
    @RequiresPermission("gestionar_clubes")
    public AdminPlanesService.Matriz matriz() {
        return servicio.matriz();
    }

    @PutMapping("/{id}/funciones/{codigo}")
    @RequiresPermission("gestionar_clubes")
    public AdminPlanesService.CambioFuncion fijarFuncion(@PathVariable Integer id, @PathVariable String codigo,
            @RequestBody FuncionRequest req) {
        return servicio.fijarFuncionDelPlan(id, codigo, req.habilitada());
    }

    @GetMapping("/clubes/{clubId}/excepciones")
    @RequiresPermission("gestionar_clubes")
    public List<AdminPlanesService.FilaExcepcion> excepciones(@PathVariable Integer clubId) {
        return servicio.excepciones(clubId);
    }

    @PutMapping("/clubes/{clubId}/excepciones/{codigo}")
    @RequiresPermission("gestionar_clubes")
    public List<AdminPlanesService.FilaExcepcion> fijarExcepcion(@PathVariable Integer clubId,
            @PathVariable String codigo, @RequestBody ExcepcionRequest req) {
        return servicio.fijarExcepcion(clubId, codigo, req.habilitada(), req.motivo());
    }

    @GetMapping("/historial")
    @RequiresPermission("gestionar_clubes")
    public List<HistorialTarifasService.Entrada> historial(@RequestParam(defaultValue = "100") int limite) {
        return historial.listar(limite);
    }
}
