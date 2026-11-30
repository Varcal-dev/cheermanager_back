package com.varcal.cheermanager.Controller.Financiero;

import com.varcal.cheermanager.Utils.RequiresPermission;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoDTO;
import com.varcal.cheermanager.Service.Caja.ConciliacionService;
import com.varcal.cheermanager.Service.Financiero.PagoService;
import com.varcal.cheermanager.DTO.Financiero.PagoResponseDTO;

@RestController
@RequestMapping("/api/pagos")
public class PagoController {

    private final PagoService pagoService;
    private final ConciliacionService conciliacionService;

    public PagoController(PagoService pagoService, ConciliacionService conciliacionService) {
        this.pagoService = pagoService;
        this.conciliacionService = conciliacionService;
    }

    @PostMapping
    @RequiresPermission("registrar_pago")
    public ResponseEntity<PagoResponseDTO> registrar(@jakarta.validation.Valid @RequestBody PagoDTO dto) {
        PagoResponseDTO pago = pagoService.registrarPago(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(pago);
    }

    @GetMapping
    @RequiresPermission("ver_pago")
    public List<PagoResponseDTO> listar() {
        return pagoService.listar();
    }

    // Listado para la pantalla: paginado y con filtros (el listado completo de arriba se conserva para quien ya lo
    // consuma, pero la pantalla de Pagos ya no lo usa).
    @GetMapping("/pagina")
    @RequiresPermission("ver_pago")
    public PaginaDTO<PagoResponseDTO> pagina(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String estado,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "20") int tamano) {
        return pagoService.listarPagina(q, estado, desde, hasta, pagina, tamano);
    }

    // Totales de las tarjetas de la pantalla (recaudado y saldo pendiente).
    @GetMapping("/resumen")
    @RequiresPermission("ver_pago")
    public Map<String, Object> resumen() {
        return pagoService.resumen();
    }

    @GetMapping("/{id}")
    @RequiresPermission("ver_pago")
    public ResponseEntity<PagoResponseDTO> obtener(@PathVariable Integer id) {
        return ResponseEntity.ok(pagoService.obtenerPorId(id));
    }

    // Historial de pagos de una factura específica (ej. pagos parciales de una mensualidad)
    @GetMapping("/factura/{facturaId}")
    @RequiresPermission("ver_pago")
    public ResponseEntity<List<PagoResponseDTO>> listarPorFactura(@PathVariable Integer facturaId) {
        return ResponseEntity.ok(pagoService.listarPorFactura(facturaId));
    }

    // Historial financiero de una persona (todas sus facturas, todos sus pagos)
    @GetMapping("/persona/{personaId}")
    @RequiresPermission("ver_pago")
    public ResponseEntity<List<PagoResponseDTO>> listarPorPersona(@PathVariable Integer personaId) {
        return ResponseEntity.ok(pagoService.listarPorPersona(personaId));
    }

    // Cuánto le falta pagar a una factura en este momento
    @GetMapping("/factura/{facturaId}/saldo")
    @RequiresPermission("ver_pago")
    public ResponseEntity<Map<String, Object>> saldoPendiente(@PathVariable Integer facturaId) {
        BigDecimal saldo = pagoService.calcularSaldoPendiente(facturaId);
        return ResponseEntity.ok(Map.of("facturaId", facturaId, "saldoPendiente", saldo));
    }

    // Cambiar el estado de un pago ya registrado (ej. de "Pendiente" a "Pagado"
    // cuando se confirma una transferencia)
    @PatchMapping("/{id}/estado")
    @RequiresPermission("modificar_pago")
    public ResponseEntity<PagoResponseDTO> actualizarEstado(@PathVariable Integer id, @RequestBody Map<String, String> body) {
        String nuevoEstado = body.get("estado");
        return ResponseEntity.ok(pagoService.actualizarEstado(id, nuevoEstado));
    }

    // Un pago conciliado no se anula: primero se le quita la conciliacion. Va aqui, y no bajo /api/conciliacion,
    // para que no dependa del plan: un club que bajo de plan tambien debe poder corregir sus pagos ya conciliados.
    @PatchMapping("/{id}/quitar-conciliacion")
    @RequiresPermission("conciliar_pagos")
    public ResponseEntity<Void> quitarConciliacion(@PathVariable Integer id) {
        conciliacionService.marcar(List.of(id), false);
        return ResponseEntity.noContent().build();
    }

    // Los pagos no se borran: se anulan con motivo (queda fecha y usuario).
    @PatchMapping("/{id}/anular")
    @RequiresPermission("anular_pago")
    public ResponseEntity<PagoResponseDTO> anular(@PathVariable Integer id, @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(pagoService.anular(id, body.get("motivo")));
    }

}