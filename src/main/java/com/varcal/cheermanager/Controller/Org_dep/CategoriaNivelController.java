package com.varcal.cheermanager.Controller.Org_dep;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.varcal.cheermanager.DTO.Org_dep.CategoriaNivelEscrituraDTO;
import com.varcal.cheermanager.Service.Org_dep.CategoriaNivelService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Utils.RequiresPermission;
import com.varcal.cheermanager.repository.Org_dep.CategoriaNivelRepository;

@RestController
@RequestMapping("/api/categorias-nivel")
public class CategoriaNivelController {

    private final CategoriaNivelService servicio;

    public CategoriaNivelController(CategoriaNivelService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    @RequiresPermission("ver_categoria_nivel")
    public List<CategoriaNivel> listarTodos() {
        return servicio.listar();
    }

    @PostMapping
    @RequiresPermission("crear_categoria_nivel")
    public ResponseEntity<CategoriaNivel> crear(@jakarta.validation.Valid @RequestBody CategoriaNivelEscrituraDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicio.crear(dto));
    }

    @PutMapping("/{id}")
    @RequiresPermission("modificar_categoria_nivel")
    public CategoriaNivel actualizar(@PathVariable Integer id, @jakarta.validation.Valid @RequestBody CategoriaNivelEscrituraDTO dto) {
        return servicio.actualizar(id, dto);
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("eliminar_categoria_nivel")
    public ResponseEntity<Void> eliminar(@PathVariable Integer id) {
        servicio.eliminar(id);
        return ResponseEntity.noContent().build();
    }
}
