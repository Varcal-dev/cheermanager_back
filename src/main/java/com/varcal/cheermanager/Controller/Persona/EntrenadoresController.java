package com.varcal.cheermanager.Controller.Persona;

import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.DTO.Comunes.Crear;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.DTO.Persona.EntrenadorDTO;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Service.Persona.EntrenadorService;
import com.varcal.cheermanager.Utils.RequiresPermission;

@RestController
@RequestMapping("/api/entrenadores")
public class EntrenadoresController {
    @Autowired
    private EntrenadorService entrenadorService;

    // Método para registrar un entrenador
    @PostMapping()
    @RequiresPermission("crear_entrenador")
    public ResponseEntity<?> registrarEntrenador(@Validated(Crear.class) @RequestBody EntrenadorDTO entrenadorDTO) {
        try {
            Entrenador entrenador = entrenadorService.registrarEntrenador(entrenadorDTO);
            return ResponseEntity.ok(entrenador);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al registrar el entrenador: " + ErrorPublico.de(e));
        }
    }

    @PatchMapping("/{id}")
    @RequiresPermission("modificar_entrenador")
    public ResponseEntity<?> modificarEntrenador(@PathVariable Integer id, @Valid @RequestBody EntrenadorDTO entrenadorDTO) {
        try {
            Entrenador entrenador = entrenadorService.modificarEntrenador(id, entrenadorDTO);
            return ResponseEntity.ok(entrenador); // Devolver el entrenador actualizado
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al modificar el entrenador: " + ErrorPublico.de(e));
        }
    }

    @GetMapping()
    @RequiresPermission("ver_entrenador")
    public ResponseEntity<?> listarEntrenadores() {
        try {
            List<Entrenador> entrenadores = entrenadorService.listarEntrenadores();
            return ResponseEntity.ok(entrenadores); // Devolver la lista de entrenadores
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al listar los entrenadores: " + ErrorPublico.de(e));
        }
    }

    /* 
    @PatchMapping("/{id}")
    @RequiresPermission("eliminar_entrenador")
    public ResponseEntity<?> eliminarEntrenador(@PathVariable Integer id) {
        try {
            entrenadorService.eliminarEntrenador(id);
            return ResponseEntity.ok("Entrenador eliminado exitosamente");
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al eliminar el entrenador: " + ErrorPublico.de(e));
        }
    }*/
}