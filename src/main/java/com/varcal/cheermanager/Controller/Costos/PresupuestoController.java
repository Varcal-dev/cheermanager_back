package com.varcal.cheermanager.Controller.Costos;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Costos.PresupuestoService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Presupuesto mensual de gastos (F2 2.4): se ve y compara con ver_presupuesto y se edita con gestionar_presupuesto. */
@RestController
@RequestMapping("/api/presupuestos")
public class PresupuestoController {

    private final PresupuestoService service;

    public PresupuestoController(PresupuestoService service) {
        this.service = service;
    }

    public record GuardarRequest(String periodo, Integer categoriaId, Integer centroId, BigDecimal monto) {
    }

    public record CopiarRequest(String periodo, Boolean sobrescribir) {
    }

    @GetMapping
    @RequiresPermission("ver_presupuesto")
    public List<PresupuestoService.Linea> anio(@RequestParam int anio) {
        return service.listarAnio(anio);
    }

    @GetMapping("/comparacion")
    @RequiresPermission("ver_presupuesto")
    public PresupuestoService.Comparacion comparar(@RequestParam String desde, @RequestParam(required = false) String hasta) {
        return service.comparar(desde, hasta);
    }

    @PutMapping
    @RequiresPermission("gestionar_presupuesto")
    public Object guardar(@RequestBody GuardarRequest r) {
        PresupuestoService.Linea l = service.guardar(r.periodo(), r.categoriaId(), r.centroId(), r.monto());
        return l == null ? Map.of("quitada", true) : l;
    }

    @PostMapping("/copiar")
    @RequiresPermission("gestionar_presupuesto")
    public Map<String, Integer> copiar(@RequestBody CopiarRequest r) {
        return Map.of("lineas", service.copiarAlRestoDelAnio(r.periodo(), Boolean.TRUE.equals(r.sobrescribir())));
    }
}
