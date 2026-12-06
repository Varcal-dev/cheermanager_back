package com.varcal.cheermanager.Controller.Persona;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.Service.Persona.LiquidacionHorasService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Pago de horas del personal (F3 3.2): vista previa y liquidacion, ambas con liquidar_horas_personal. */
@RestController
@RequestMapping("/api/liquidacion-horas")
public class LiquidacionHorasController {

    private final LiquidacionHorasService service;

    public LiquidacionHorasController(LiquidacionHorasService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("liquidar_horas_personal")
    public LiquidacionHorasService.Vista vistaPrevia(@RequestParam Integer entrenadorId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return service.vistaPrevia(entrenadorId, desde, hasta);
    }

    @PostMapping
    @RequiresPermission("liquidar_horas_personal")
    public LiquidacionHorasService.Resultado liquidar(@RequestBody LiquidacionHorasService.Solicitud s) {
        return service.liquidar(s);
    }
}
