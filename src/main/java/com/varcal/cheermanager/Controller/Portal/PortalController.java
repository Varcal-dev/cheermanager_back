package com.varcal.cheermanager.Controller.Portal;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.DTO.Financiero.FacturaResponseDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoResponseDTO;
import com.varcal.cheermanager.Service.Org_dep.SolicitudInscripcionService.SolicitudResponse;
import com.varcal.cheermanager.Service.Portal.PortalService;
import com.varcal.cheermanager.Service.Portal.PortalService.*;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Portal de deportistas y acudientes. Solo lectura, salvo pedir/cancelar la inscripcion a una temporada. */
@RestController
@RequestMapping("/api/portal")
public class PortalController {

    public record NuevaSolicitud(@jakarta.validation.constraints.NotNull(message = "Indica la temporada") Integer temporadaId,
            @jakarta.validation.constraints.Size(max = 300, message = "Las observaciones admiten maximo 300 caracteres") String observaciones) {
    }

    private final PortalService service;

    public PortalController(PortalService service) {
        this.service = service;
    }

    public record NuevaSolicitudTitular(
            @jakarta.validation.constraints.NotNull(message = "Indica el tipo de solicitud") com.varcal.cheermanager.Models.Legal.SolicitudTitular.Tipo tipo,
            @jakarta.validation.constraints.NotBlank(message = "Describe tu solicitud")
            @jakarta.validation.constraints.Size(max = 2000, message = "La descripcion admite maximo 2000 caracteres") String descripcion,
            Integer deportistaId) {
    }

    @PostMapping("/solicitudes-titular")
    @RequiresPermission("acceder_portal")
    public org.springframework.http.ResponseEntity<?> radicarSolicitud(
            @jakarta.validation.Valid @RequestBody NuevaSolicitudTitular body) {
        return org.springframework.http.ResponseEntity.status(201)
                .body(service.radicarSolicitud(body.tipo(), body.descripcion(), body.deportistaId()));
    }

    @GetMapping("/solicitudes-titular")
    @RequiresPermission("acceder_portal")
    public java.util.List<com.varcal.cheermanager.Service.Legal.SolicitudTitularService.Vista> misSolicitudes() {
        return service.misSolicitudes();
    }

    @GetMapping("/yo")
    @RequiresPermission("acceder_portal")
    public MiPerfil yo() {
        return service.perfil();
    }

    /** Perfil 360 del deportista (estado, facturacion si corresponde, asistencia y evolucion tecnica). */
    @GetMapping("/deportistas/{id}/resumen")
    @RequiresPermission("acceder_portal")
    public com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.Perfil resumen(@PathVariable Integer id) {
        return service.resumen(id);
    }

    @GetMapping("/deportistas/{id}/resumen/competencia")
    @RequiresPermission("acceder_portal")
    public com.varcal.cheermanager.Service.Perfil.PerfilCompetenciaSaludService.DatosCompetencia resumenCompetencia(
            @PathVariable Integer id) {
        return service.competenciaPerfil(id);
    }

    /** Estado y diagnostico (sin seguimientos clinicos). */
    @GetMapping("/deportistas/{id}/resumen/salud")
    @RequiresPermission("acceder_portal")
    public com.varcal.cheermanager.Service.Perfil.PerfilCompetenciaSaludService.DatosSalud resumenSalud(
            @PathVariable Integer id) {
        return service.saludPerfil(id);
    }

    @GetMapping("/deportistas/{id}/facturas")
    @RequiresPermission("acceder_portal")
    public List<FacturaResponseDTO> facturas(@PathVariable Integer id) {
        return service.facturas(id);
    }

    @GetMapping("/deportistas/{id}/pagos")
    @RequiresPermission("acceder_portal")
    public List<PagoResponseDTO> pagos(@PathVariable Integer id) {
        return service.pagos(id);
    }

    @GetMapping("/deportistas/{id}/asistencias")
    @RequiresPermission("acceder_portal")
    public List<AsistenciaItem> asistencias(@PathVariable Integer id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return service.asistencias(id, desde, hasta);
    }

    @GetMapping("/deportistas/{id}/evaluaciones")
    @RequiresPermission("acceder_portal")
    public List<EvaluacionItem> evaluaciones(@PathVariable Integer id) {
        return service.evaluaciones(id);
    }

    @GetMapping("/deportistas/{id}/objetivos")
    @RequiresPermission("acceder_portal")
    public List<ObjetivoItem> objetivos(@PathVariable Integer id) {
        return service.objetivos(id);
    }

    @GetMapping("/deportistas/{id}/rutinas")
    @RequiresPermission("acceder_portal")
    public List<RutinaItem> rutinas(@PathVariable Integer id) {
        return service.rutinas(id);
    }

    @GetMapping("/deportistas/{id}/carnet")
    @RequiresPermission("acceder_portal")
    public com.varcal.cheermanager.Service.Carnet.CarnetService.Carnet carnet(@PathVariable Integer id) {
        return service.carnet(id);
    }

    @GetMapping("/deportistas/{id}/foto")
    @RequiresPermission("acceder_portal")
    public ResponseEntity<?> foto(@PathVariable Integer id) {
        try {
            return ResponseEntity.ok().contentType(org.springframework.http.MediaType.IMAGE_JPEG).body(service.foto(id));
        } catch (Exception e) {
            return ResponseEntity.status(404).body("Sin foto");
        }
    }

    @GetMapping("/deportistas/{id}/horarios")
    @RequiresPermission("acceder_portal")
    public List<HorarioItem> horarios(@PathVariable Integer id) {
        return service.horarios(id);
    }

    @GetMapping("/temporadas-abiertas")
    @RequiresPermission("acceder_portal")
    public List<TemporadaItem> temporadasAbiertas() {
        return service.temporadasAbiertas();
    }

    @GetMapping("/deportistas/{id}/solicitudes")
    @RequiresPermission("acceder_portal")
    public List<SolicitudResponse> solicitudes(@PathVariable Integer id) {
        return service.solicitudes(id);
    }

    @PostMapping("/deportistas/{id}/solicitudes")
    @RequiresPermission("acceder_portal")
    public ResponseEntity<SolicitudResponse> solicitar(@PathVariable Integer id, @jakarta.validation.Valid @RequestBody NuevaSolicitud req) {
        return ResponseEntity.status(201).body(service.solicitar(id, req.temporadaId(), req.observaciones()));
    }

    @PatchMapping("/solicitudes/{id}/cancelar")
    @RequiresPermission("acceder_portal")
    public SolicitudResponse cancelar(@PathVariable Integer id) {
        return service.cancelarSolicitud(id);
    }
}
