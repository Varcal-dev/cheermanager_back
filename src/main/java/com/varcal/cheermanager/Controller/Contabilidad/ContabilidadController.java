package com.varcal.cheermanager.Controller.Contabilidad;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Contabilidad.FlujoCajaService;
import com.varcal.cheermanager.Service.Contabilidad.PendientesPeriodoService;
import com.varcal.cheermanager.Service.Contabilidad.PaqueteContableService;
import com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Cierre mensual con el contador: flujo de caja, estado del mes, entrega y reapertura. */
@RestController
@RequestMapping("/api/contabilidad")
public class ContabilidadController {

    public record Motivo(String motivo) {
    }

    public record VistaPeriodo(PeriodoContableService.PeriodoDTO periodo, PendientesPeriodoService.Pendientes pendientes,
                               List<PeriodoContableService.EventoDTO> historial, boolean puedeEntregar) {
    }

    private final PeriodoContableService periodos;
    private final PendientesPeriodoService pendientes;
    private final FlujoCajaService flujo;

    private final PaqueteContableService paquete;

    public ContabilidadController(PeriodoContableService periodos, PendientesPeriodoService pendientes, FlujoCajaService flujo,
                                  PaqueteContableService paquete) {
        this.paquete = paquete;
        this.periodos = periodos;
        this.pendientes = pendientes;
        this.flujo = flujo;
    }

    @GetMapping("/flujo-caja")
    @RequiresPermission("ver_tesoreria")
    public FlujoCajaService.Flujo flujoCaja(@RequestParam String periodo) {
        return flujo.flujo(periodo);
    }

    @GetMapping("/periodos")
    @RequiresPermission("ver_tesoreria")
    public List<PeriodoContableService.PeriodoDTO> listar() {
        return periodos.listar();
    }

    @GetMapping("/periodos/{periodo}")
    @RequiresPermission("ver_tesoreria")
    public VistaPeriodo ver(@PathVariable String periodo) {
        return vista(periodo);
    }

    @PostMapping("/periodos/{periodo}/entregar")
    @RequiresPermission("cerrar_periodo")
    public VistaPeriodo entregar(@PathVariable String periodo) {
        periodos.entregar(periodo, SuscripcionService.hoy());
        return vista(periodo);
    }

    @PostMapping("/periodos/{periodo}/reabrir")
    @RequiresPermission("reabrir_periodo")
    public VistaPeriodo reabrir(@PathVariable String periodo, @RequestBody Motivo req) {
        periodos.reabrir(periodo, req == null ? null : req.motivo());
        return vista(periodo);
    }

    /** ZIP del mes entregado (CSV + soportes). Cada descarga queda en la auditoria. */
    @GetMapping("/periodos/{periodo}/paquete")
    @RequiresPermission("descargar_paquete_contable")
    public org.springframework.http.ResponseEntity<byte[]> descargarPaquete(@PathVariable String periodo) {
        var p = paquete.generar(periodo);
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment().filename(p.nombre()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(org.springframework.http.MediaType.parseMediaType("application/zip"))
                .body(p.contenido());
    }

    private VistaPeriodo vista(String periodo) {
        var ym = PeriodoContableService.parsear(periodo);
        var dto = periodos.estado(periodo);
        boolean puede = !ym.isBefore(java.time.YearMonth.from(SuscripcionService.hoy())) ? false : !"ENTREGADO".equals(dto.estado());
        return new VistaPeriodo(dto, pendientes.calcular(ym), periodos.historial(periodo), puede);
    }
}
