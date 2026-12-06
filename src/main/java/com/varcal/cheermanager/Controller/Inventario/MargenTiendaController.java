package com.varcal.cheermanager.Controller.Inventario;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Service.Inventario.MargenTiendaService;
import com.varcal.cheermanager.Utils.RequiresPermission;

/** Margen de la tienda por producto y valor del inventario (F2 2.5). */
@RestController
@RequestMapping("/api/inventario/margen")
public class MargenTiendaController {

    private final MargenTiendaService service;

    public MargenTiendaController(MargenTiendaService service) {
        this.service = service;
    }

    @GetMapping
    @RequiresPermission("ver_costos_margen")
    public MargenTiendaService.Informe informe(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return service.informe(desde, hasta);
    }
}
