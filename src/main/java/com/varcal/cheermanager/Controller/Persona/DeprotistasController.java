package com.varcal.cheermanager.Controller.Persona;

import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.DTO.Comunes.Crear;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaVistaDTO;
import com.varcal.cheermanager.DTO.Persona.HistorialDeportistaEstadoDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaPerfilCompletoDTO;
import com.varcal.cheermanager.DTO.Persona.VincularDeportistaUsuarioDTO;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Financiero.Convenio;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Historiales.HistorialMedicoService;
import com.varcal.cheermanager.Service.Org_dep.GrupoEntrenamientoService;
import com.varcal.cheermanager.Service.Persona.FotoDeportistaService;
import com.varcal.cheermanager.Service.Persona.DeportistaConsultaService;
import com.varcal.cheermanager.Service.Persona.PersonaService;
import com.varcal.cheermanager.Service.Persona.CuentaAccesoService;
import com.varcal.cheermanager.Utils.RequiresPermission;
import com.varcal.cheermanager.repository.Financiero.ConvenioRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.DTO.Persona.HistorialMedicoDTO;
import com.varcal.cheermanager.DTO.Persona.ValidarDocumentoDTO;
import com.varcal.cheermanager.DTO.Org_dep.GruposElegiblesResponseDTO;
import com.varcal.cheermanager.Service.Org_dep.GrupoEntrenamientoService;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@RestController
@RequestMapping("/api/deportistas")
public class DeprotistasController {
    @Autowired
    private PersonaService personaService;

    @Autowired
    private FotoDeportistaService fotoService;

    @Autowired
    private DeportistaConsultaService consultaService;

    @Autowired
    private CuentaAccesoService cuentaService;

    @Autowired
    private ConvenioRepository convenioRepository;

    @Autowired
    private DeportistaRepository deportistaRepository;

    @Autowired
    private HistorialMedicoService historialMedicoService;

    @Autowired
    private GrupoEntrenamientoService grupoEntrenamientoService;

    // Método para registrar un deportista
    @PostMapping()
    @RequiresPermission("crear_deportista")
    public ResponseEntity<?> registrarDeportista(@Validated(Crear.class) @RequestBody DeportistaDTO deportistaDTO) {
        try {
            Deportista deportista = personaService.registrarDeportista(deportistaDTO);
            return ResponseEntity.ok(deportista);
        } catch (RuntimeException e) {
            // Validaciones de negocio (documento repetido, nivel/convenio que no existen en este club...)
            return ResponseEntity.badRequest().body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al registrar el deportista");
        }
    }

    @PutMapping("/{id}")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> modificarDeportista(@PathVariable Integer id, @Valid @RequestBody DeportistaDTO deportistaDTO) {
        try {
            Deportista deportista = personaService.modificarDeportista(id, deportistaDTO);
            return ResponseEntity.ok(deportista); // Devolver el deportista actualizado
        } catch (org.springframework.dao.OptimisticLockingFailureException e) {
            // Otro usuario guardo antes: que llegue al GlobalExceptionHandler como 409, no como 404 de abajo.
            throw e;
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al modificar el deportista: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}/perfil-completo")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> obtenerPerfilCompleto(@PathVariable Integer id) {
        try {
            DeportistaPerfilCompletoDTO perfil = consultaService.obtenerPerfilCompleto(id);
            return ResponseEntity.ok(perfil);
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener el perfil completo: " + ErrorPublico.de(e));
        }
    }

    // Busqueda ligera por nombre (paleta de comandos): minimo 2 letras, hasta 20 resultados.
    @GetMapping("/buscar")
    @RequiresPermission("ver_deportista")
    public List<com.varcal.cheermanager.DTO.Persona.DeportistaBusquedaDTO> buscar(
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "limite", defaultValue = "6") int limite) {
        return consultaService.buscarDeportistas(q, limite);
    }

    // Lista minima para selectores (no el listado completo con detalles).
    @GetMapping("/opciones")
    @RequiresPermission("ver_deportista")
    public List<com.varcal.cheermanager.DTO.Persona.DeportistaOpcionDTO> opciones() {
        return consultaService.listarDeportistasOpciones();
    }

    @GetMapping()
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> listarDeportistas(
            @RequestParam(value = "estado", required = false) Integer estadoId,
            @RequestParam(value = "nivel", required = false) Integer nivelId,
            @RequestParam(value = "grupo", required = false) Integer grupoId) {
        try {
            List<DeportistaVistaDTO> deportistas;

            if (estadoId != null || nivelId != null || grupoId != null) {
                deportistas = consultaService.listarDeportistasConFiltros(estadoId, nivelId, grupoId);
            } else {
                deportistas = consultaService.listarDeportistasConDetalles();
            }

            return ResponseEntity.ok(deportistas);
        } catch (Exception e) {
            e.printStackTrace(); // 👈 agregar acá
            return ResponseEntity.status(500).body("Error al listar los deportistas: " + ErrorPublico.de(e));
        }
    }

    public record ReactivarRequest(String motivo) {
    }

    /** Reactiva a un deportista retirado (estado Activo + usuario). La inscripcion se hace con una matricula nueva. */
    @PatchMapping("/{id}/reactivar")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> reactivarDeportista(@PathVariable Integer id,
            @RequestBody(required = false) ReactivarRequest req) {
        try {
            return ResponseEntity.ok(personaService.reactivarDeportista(id, req == null ? null : req.motivo()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(409).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al reactivar el deportista: " + ErrorPublico.de(e));
        }
    }

    @PatchMapping("/{id}")
    @RequiresPermission("eliminar_deportista")
    public ResponseEntity<?> eliminarDeportista(@PathVariable Integer id) {
        try {
            personaService.eliminarDeportista(id);
            return ResponseEntity.ok("Deportista eliminado exitosamente");
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al eliminar el deportista: " + ErrorPublico.de(e));
        }
    }

    @PutMapping("/{id}/convenio")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> asignarConvenio(
            @PathVariable Integer id,
            @RequestBody Integer convenioId) {
        Optional<Deportista> optional = deportistaRepository.findById(id);
        Optional<Convenio> convenio = convenioRepository.findById(convenioId);

        if (optional.isEmpty() || convenio.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        Deportista deportista = optional.get();
        deportista.setConvenioId(convenio.get().getId());
        deportistaRepository.save(deportista);

        return ResponseEntity.ok("Convenio asignado correctamente.");
    }

    @PostMapping("/{id}/usuario")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> vincularUsuario(
            @PathVariable Integer id,
            @Valid @RequestBody VincularDeportistaUsuarioDTO dto) {
        try {
            cuentaService.vincularDeportistaConUsuario(id, dto.getUsuarioId());
            return ResponseEntity.ok("Deportista vinculado al usuario exitosamente");
        } catch (RuntimeException e) {
            return ResponseEntity.status(400).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al vincular deportista con usuario: " + ErrorPublico.de(e));
        }
    }

    @DeleteMapping("/{id}/usuario")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> desvinculcarUsuario(@PathVariable Integer id) {
        try {
            cuentaService.desvinculcarDeportistaDeUsuario(id);
            return ResponseEntity.ok("Deportista desvinculado del usuario exitosamente");
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al desvinculcar deportista: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}/usuario")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> obtenerUsuarioVinculado(@PathVariable Integer id) {
        try {
            Usuario usuario = cuentaService.obtenerUsuarioDeDeportista(id);
            return ResponseEntity.ok(new com.varcal.cheermanager.DTO.Ath.UsuarioDTO(usuario));
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener usuario vinculado: " + ErrorPublico.de(e));
        }
    }

    @PostMapping("/validar-documento")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> validarDocumento(@RequestParam(value = "documento") String numeroDocumento) {
        try {
            ValidarDocumentoDTO resultado = personaService.validarDocumentoUnico(numeroDocumento);
            return ResponseEntity.ok(resultado);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al validar documento: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}/historial-estado")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> obtenerHistorialEstado(@PathVariable Integer id) {
        try {
            List<HistorialDeportistaEstadoDTO> historial = consultaService.obtenerHistorialEstadoDeportista(id);
            return ResponseEntity.ok(historial);
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener historial de estado: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/historial-estado/todos")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> obtenerHistorialEstadoGlobal() {
        try {
            List<HistorialDeportistaEstadoDTO> historial = consultaService.obtenerHistorialEstadoGlobal();
            return ResponseEntity.ok(historial);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener historial global de estado: " + ErrorPublico.de(e));
        }
    }

    @PostMapping("/{id}/foto")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> guardarFoto(
            @PathVariable Integer id,
            @RequestParam("archivo") MultipartFile archivo) {
        try {
            var resultado = fotoService.guardarFotoDeportista(id, archivo);
            if (resultado.isExitoso()) {
                return ResponseEntity.ok(resultado);
            } else {
                return ResponseEntity.status(400).body(resultado);
            }
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al guardar la foto: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}/foto")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> obtenerFoto(@PathVariable Integer id) {
        try {
            byte[] imagen = fotoService.obtenerFotoDeportista(id);
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_JPEG)
                    .body(imagen);
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener la foto: " + ErrorPublico.de(e));
        }
    }

    @DeleteMapping("/{id}/foto")
    @RequiresPermission("modificar_deportista")
    public ResponseEntity<?> eliminarFoto(@PathVariable Integer id) {
        try {
            fotoService.eliminarFotoDeportista(id);
            return ResponseEntity.ok("Foto eliminada exitosamente");
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al eliminar la foto: " + ErrorPublico.de(e));
        }
    }

    // Endpoints para historial médico
    @PostMapping("/{id}/historial-medico")
    @RequiresPermission("crear_historial_medico")
    public ResponseEntity<?> crearHistorialMedico(@PathVariable Integer id, @Valid @RequestBody HistorialMedicoDTO dto) {
        try {
            HistorialMedicoDTO result = historialMedicoService.crearHistorialMedicoDeDeportista(id, dto);
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return ResponseEntity.status(400).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al crear historial médico: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}/historial-medico")
    @RequiresPermission("ver_historial_medico")
    public ResponseEntity<?> obtenerHistorialMedico(@PathVariable Integer id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<HistorialMedicoDTO> result = historialMedicoService.obtenerHistorialMedicoPorDeportista(id, pageable);
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener historial médico: " + ErrorPublico.de(e));
        }
    }

    @GetMapping("/{id}/grupos-elegibles")
    @RequiresPermission("ver_deportista")
    public ResponseEntity<?> obtenerGruposElegibles(@PathVariable Integer id) {
        try {
            GruposElegiblesResponseDTO resultado = grupoEntrenamientoService
                    .obtenerGruposElegiblesParaDeportista(id);
            return ResponseEntity.ok(resultado);
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(ErrorPublico.de(e));
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al obtener grupos elegibles: " + ErrorPublico.de(e));
        }
    }

}