package com.varcal.cheermanager.Controller.Gastos;

import java.util.List;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.Service.Auth.AuthService;
import com.varcal.cheermanager.Service.Gastos.GastoService;
import com.varcal.cheermanager.Utils.AuthenticatedUserUtil;
import com.varcal.cheermanager.Utils.RequiresPermission;

/**
 * Gastos y cuentas por pagar: ver_gastos (consultar), registrar_gasto, pagar_gasto y anular_gasto. «Registrar y pagar
 * ahora» exige registrar_gasto Y pagar_gasto.
 */
@RestController
@RequestMapping("/api/gastos")
public class GastoController {

    public record Anulacion(String motivo) {
    }

    private final GastoService service;
    private final AuthService auth;

    public GastoController(GastoService service, AuthService auth) {
        this.service = service;
        this.auth = auth;
    }

    @GetMapping
    @RequiresPermission("ver_gastos")
    public PaginaDTO<GastoService.ObligacionDTO> listar(@RequestParam(required = false) String q,
            @RequestParam(required = false) String estado, @RequestParam(required = false) Integer terceroId,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "20") int tamano) {
        return service.listar(q, estado, terceroId, pagina, tamano);
    }

    @GetMapping("/{id}")
    @RequiresPermission("ver_gastos")
    public GastoService.ObligacionDTO obtener(@PathVariable Integer id) {
        return service.obtener(id);
    }

    @PostMapping
    @RequiresPermission("registrar_gasto")
    public GastoService.Resultado crear(@RequestBody GastoService.ObligacionRequest req) {
        if (req != null && req.pagarAhora() != null
                && !auth.tienePermiso(AuthenticatedUserUtil.getCurrentUserId().intValue(), "pagar_gasto")) {
            throw new AccessDeniedException("No tienes permiso para pagar gastos");
        }
        return service.crear(req);
    }

    @PostMapping("/{id}/anular")
    @RequiresPermission("anular_gasto")
    public GastoService.ObligacionDTO anular(@PathVariable Integer id, @RequestBody Anulacion req) {
        return service.anular(id, req == null ? null : req.motivo());
    }

    @GetMapping("/{id}/reparto")
    @RequiresPermission("ver_gastos")
    public com.varcal.cheermanager.Service.Costos.CentroCostoService.Reparto reparto(@PathVariable Integer id) {
        return service.reparto(id);
    }

    /** Reparte el gasto entre centros de costo (por porcentaje o por valor); sin lineas lo deja sin asignar. */
    @PutMapping("/{id}/reparto")
    @RequiresPermission("registrar_gasto")
    public com.varcal.cheermanager.Service.Costos.CentroCostoService.Reparto repartir(
            @PathVariable Integer id, @RequestBody List<com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaRequest> lineas) {
        return service.repartir(id, lineas);
    }

    /** Aprobar un gasto recurrente pendiente; puede ajustar los valores antes (solo mientras esta pendiente). */
    @PostMapping("/{id}/aprobar")
    @RequiresPermission("aprobar_gasto")
    public GastoService.ObligacionDTO aprobar(@PathVariable Integer id, @RequestBody(required = false) GastoService.Ajuste ajuste) {
        return service.aprobar(id, ajuste);
    }

    @PostMapping("/{id}/rechazar")
    @RequiresPermission("aprobar_gasto")
    public GastoService.ObligacionDTO rechazar(@PathVariable Integer id, @RequestBody Anulacion req) {
        return service.rechazar(id, req == null ? null : req.motivo());
    }

    // ---- Pagos y anticipos ----

    @PostMapping("/pagos")
    @RequiresPermission("pagar_gasto")
    public GastoService.Resultado pagar(@RequestBody GastoService.PagoRequest req) {
        return service.pagar(req);
    }

    @PostMapping("/pagos/{id}/aplicar")
    @RequiresPermission("pagar_gasto")
    public GastoService.Resultado aplicar(@PathVariable Integer id, @RequestBody List<GastoService.AplicacionRequest> aplicaciones) {
        return service.aplicar(id, aplicaciones);
    }

    @PostMapping("/pagos/{id}/anular")
    @RequiresPermission("anular_gasto")
    public GastoService.PagoDTO anularPago(@PathVariable Integer id, @RequestBody Anulacion req) {
        return service.anularPago(id, req == null ? null : req.motivo());
    }

    @GetMapping("/terceros/{terceroId}/pagos")
    @RequiresPermission("ver_gastos")
    public List<GastoService.PagoDTO> pagos(@PathVariable Integer terceroId) {
        return service.listarPagos(terceroId);
    }

    @GetMapping("/terceros/{terceroId}/saldo")
    @RequiresPermission("ver_gastos")
    public GastoService.SaldoTerceroDTO saldo(@PathVariable Integer terceroId) {
        return service.saldoTercero(terceroId);
    }
}
