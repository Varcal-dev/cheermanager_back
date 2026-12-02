package com.varcal.cheermanager.Controller.Tesoreria;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Tesoreria. Permisos del club (V51): ver_tesoreria (consultar) y gestionar_cuentas (crear/editar cuentas y mapeo). */
@RestController
@RequestMapping("/api/tesoreria")
public class TesoreriaController {

    public record MapeoRequest(Integer cuentaId) {
    }

    private final TesoreriaService tesoreria;

    public TesoreriaController(TesoreriaService tesoreria) {
        this.tesoreria = tesoreria;
    }

    @GetMapping("/cuentas")
    @RequiresPermission("ver_tesoreria")
    public List<TesoreriaService.CuentaDTO> cuentas() {
        return tesoreria.listarCuentas();
    }

    @PostMapping("/cuentas")
    @RequiresPermission("gestionar_cuentas")
    public TesoreriaService.CuentaDTO crear(@RequestBody TesoreriaService.CuentaRequest req) {
        return tesoreria.crearCuenta(req);
    }

    @PutMapping("/cuentas/{id}")
    @RequiresPermission("gestionar_cuentas")
    public TesoreriaService.CuentaDTO actualizar(@PathVariable Integer id,
            @RequestBody TesoreriaService.CuentaRequest req) {
        return tesoreria.actualizarCuenta(id, req);
    }

    @GetMapping("/metodos")
    @RequiresPermission("ver_tesoreria")
    public List<TesoreriaService.MapeoDTO> metodos() {
        return tesoreria.listarMapeos();
    }

    @PutMapping("/metodos/{metodoPagoId}")
    @RequiresPermission("gestionar_cuentas")
    public TesoreriaService.MapeoDTO asignar(@PathVariable Integer metodoPagoId, @RequestBody MapeoRequest req) {
        return tesoreria.asignarMapeo(metodoPagoId, req == null ? null : req.cuentaId());
    }

    @GetMapping("/movimientos")
    @RequiresPermission("ver_tesoreria")
    public PaginaDTO<TesoreriaService.MovimientoDTO> movimientos(
            @RequestParam(required = false) Integer cuentaId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "20") int tamano) {
        return tesoreria.listarMovimientos(cuentaId, desde, hasta, pagina, tamano);
    }
}
