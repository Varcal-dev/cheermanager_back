package com.varcal.cheermanager.Service.Org_dep;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.varcal.cheermanager.DTO.Org_dep.CategoriaNivelEscrituraDTO;
import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.EstadoCategoriaNivel;
import com.varcal.cheermanager.repository.Org_dep.CategoriaNivelRepository;
import com.varcal.cheermanager.repository.Org_dep.DivisionRepository;
import com.varcal.cheermanager.repository.Org_dep.EstadoCategoriaNivelRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Org_dep.NivelRepository;

/** Alta, edicion y baja de categorias de nivel: sin esto un nivel o division nuevos no servian para armar grupos. */
@Service
public class CategoriaNivelService {

    private final CategoriaNivelRepository categorias;
    private final NivelRepository niveles;
    private final DivisionRepository divisiones;
    private final EstadoCategoriaNivelRepository estados;
    private final GrupoEntrenamientoRepository grupos;

    public CategoriaNivelService(CategoriaNivelRepository categorias, NivelRepository niveles,
            DivisionRepository divisiones, EstadoCategoriaNivelRepository estados, GrupoEntrenamientoRepository grupos) {
        this.categorias = categorias;
        this.niveles = niveles;
        this.divisiones = divisiones;
        this.estados = estados;
        this.grupos = grupos;
    }

    public List<CategoriaNivel> listar() {
        return categorias.findAll();
    }

    @Transactional
    public CategoriaNivel crear(CategoriaNivelEscrituraDTO dto) {
        validarRangos(dto);
        String nombre = dto.getNombre().trim();
        if (categorias.existsByNivelIdAndDivisionIdAndNombreIgnoreCase(dto.getNivelId(), dto.getDivisionId(), nombre)) {
            throw new IllegalStateException("Ya existe la categoría '" + nombre + "' en ese nivel y división.");
        }
        CategoriaNivel c = new CategoriaNivel();
        aplicar(c, dto, nombre);
        return categorias.save(c);
    }

    @Transactional
    public CategoriaNivel actualizar(Integer id, CategoriaNivelEscrituraDTO dto) {
        CategoriaNivel c = categorias.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Categoría no encontrada"));
        validarRangos(dto);
        String nombre = dto.getNombre().trim();
        if (categorias.existsByNivelIdAndDivisionIdAndNombreIgnoreCaseAndIdNot(dto.getNivelId(), dto.getDivisionId(), nombre, id)) {
            throw new IllegalStateException("Ya existe otra categoría '" + nombre + "' en ese nivel y división.");
        }
        aplicar(c, dto, nombre);
        return categorias.save(c);
    }

    @Transactional
    public void eliminar(Integer id) {
        CategoriaNivel c = categorias.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Categoría no encontrada"));
        if (grupos.existsByCategoriaNivelId(id)) {
            throw new IllegalStateException("No se puede eliminar la categoría '" + c.getNombre()
                    + "': hay grupos de entrenamiento que la usan. Puedes marcarla como inactiva.");
        }
        categorias.delete(c);
    }

    private void aplicar(CategoriaNivel c, CategoriaNivelEscrituraDTO dto, String nombre) {
        c.setNombre(nombre);
        c.setNivel(niveles.findById(dto.getNivelId()).orElseThrow(() -> new IllegalArgumentException("El nivel indicado no existe.")));
        c.setDivision(divisiones.findById(dto.getDivisionId()).orElseThrow(() -> new IllegalArgumentException("La división indicada no existe.")));
        c.setAñoNacimientoMin(dto.getAñoNacimientoMin());
        c.setAñoNacimientoMax(dto.getAñoNacimientoMax());
        c.setCantidadMin(dto.getCantidadMin());
        c.setCantidadMax(dto.getCantidadMax());
        boolean activa = dto.getActiva() == null || dto.getActiva();
        if (c.getEstadoCategoriaNivel() == null || dto.getActiva() != null) {
            String nombreEstado = activa ? "Activa" : "Inactiva";
            EstadoCategoriaNivel e = estados.findAll().stream()
                    .filter(x -> nombreEstado.equalsIgnoreCase(x.getNombre())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Falta el estado '" + nombreEstado + "' en el catálogo de estados de categoría."));
            c.setEstadoCategoriaNivel(e);
        }
    }

    static void validarRangos(CategoriaNivelEscrituraDTO d) {
        if (d.getAñoNacimientoMin() != null && d.getAñoNacimientoMax() != null
                && d.getAñoNacimientoMin() > d.getAñoNacimientoMax()) {
            throw new IllegalArgumentException("El año de nacimiento mínimo no puede ser mayor al máximo.");
        }
        if (d.getCantidadMin() != null && d.getCantidadMax() != null && d.getCantidadMin() > d.getCantidadMax()) {
            throw new IllegalArgumentException("La cantidad mínima no puede ser mayor a la máxima.");
        }
    }
}
