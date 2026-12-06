package com.varcal.cheermanager.Controller.Costos;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Service.Costos.CostoMargenService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Costo y margen por centro, deportista y temporada (F2 2.3). Con temporadaId o con desde/hasta. */
@RestController
@RequestMapping("/api/costos/margen")
public class CostoMargenController {

    private final CostoMargenService service;

    public CostoMargenController(CostoMargenService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_costos_margen")
    public CostoMargenService.Informe informe(@RequestParam(required = false) Integer temporadaId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return service.informe(temporadaId, desde, hasta);
    }
}
