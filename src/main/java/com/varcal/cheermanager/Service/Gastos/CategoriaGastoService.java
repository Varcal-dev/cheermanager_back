package com.varcal.cheermanager.Service.Gastos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;

/** Categorias de gasto (F1 1.3): un nivel de subcategorias, codigo contable opcional que llena el contador. */
@Service
public class CategoriaGastoService {

    public static final List<String> BASE = List.of("Arrendamiento", "Servicios públicos", "Honorarios y nómina",
            "Entrenadores y jueces", "Material deportivo", "Uniformes", "Eventos y competencias", "Transporte y viajes",
            "Mercadeo", "Impuestos", "Gastos bancarios", "Otros");

    public record CategoriaRequest(String nombre, Integer padreId, String codigoContable, Boolean activa) {
    }

    private static final Pattern CODIGO = Pattern.compile("^[A-Za-z0-9.\\-]{1,20}$");

    private final CategoriaGastoRepository categorias;

    public CategoriaGastoService(CategoriaGastoRepository categorias) {
        this.categorias = categorias;
    }

    @Transactional(readOnly = true)
    public List<CategoriaGasto> listar() {
        return categorias.findAllByOrderByNombreAsc();
    }

    @Transactional
    public CategoriaGasto crear(CategoriaRequest req) {
        CategoriaGasto c = new CategoriaGasto();
        aplicar(c, req);
        c.setActiva(req.activa() == null || req.activa());
        return categorias.save(c);
    }

    @Transactional
    public CategoriaGasto actualizar(Integer id, CategoriaRequest req) {
        CategoriaGasto c = categorias.findById(id).orElseThrow(() -> new IllegalArgumentException("Categoría no encontrada"));
        aplicar(c, req);
        if (req.activa() != null) {
            if (!req.activa() && Boolean.TRUE.equals(c.getActiva())
                    && categorias.findByPadreId(c.getId()).stream().anyMatch(h -> Boolean.TRUE.equals(h.getActiva()))) {
                throw new IllegalArgumentException("Desactiva primero las subcategorías de «" + c.getNombre() + "»");
            }
            c.setActiva(req.activa());
        }
        return categorias.save(c);
    }

    private void aplicar(CategoriaGasto c, CategoriaRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos de la categoría");
        String nombre = req.nombre() == null ? "" : req.nombre().trim();
        if (nombre.isEmpty() || nombre.length() > 80) {
            throw new IllegalArgumentException("El nombre de la categoría es obligatorio (máximo 80 caracteres)");
        }
        var igual = categorias.findByNombreIgnoreCase(nombre);
        if (igual.isPresent() && !igual.get().getId().equals(c.getId())) {
            throw new IllegalArgumentException("Ya existe una categoría con ese nombre");
        }
        if (req.padreId() != null) {
            CategoriaGasto padre = categorias.findById(req.padreId())
                    .orElseThrow(() -> new IllegalArgumentException("La categoría principal no existe"));
            if (padre.getPadreId() != null) {
                throw new IllegalArgumentException("Solo hay un nivel de subcategorías");
            }
            if (padre.getId().equals(c.getId())) throw new IllegalArgumentException("Una categoría no puede ser su propia subcategoría");
            if (c.getId() != null && !categorias.findByPadreId(c.getId()).isEmpty()) {
                throw new IllegalArgumentException("«" + c.getNombre() + "» tiene subcategorías: no puede pasar a ser subcategoría");
            }
        }
        String codigo = req.codigoContable() == null ? "" : req.codigoContable().trim();
        if (!codigo.isEmpty() && !CODIGO.matcher(codigo).matches()) {
            throw new IllegalArgumentException("El código contable admite letras, números, punto y guion (máximo 20)");
        }
        c.setNombre(nombre);
        c.setPadreId(req.padreId());
        c.setCodigoContable(codigo.isEmpty() ? null : codigo);
    }

    /** Solo el codigo contable (lo llena el contador con editar_codigo_contable). */
    @Transactional
    public CategoriaGasto actualizarCodigoContable(Integer id, String codigoContable) {
        CategoriaGasto c = categorias.findById(id == null ? -1 : id).orElseThrow(() -> new IllegalArgumentException("Categoría no encontrada"));
        String codigo = codigoContable == null ? "" : codigoContable.trim();
        if (!codigo.isEmpty() && !CODIGO.matcher(codigo).matches()) {
            throw new IllegalArgumentException("El código contable admite letras, números, punto y guion (máximo 20)");
        }
        c.setCodigoContable(codigo.isEmpty() ? null : codigo);
        return categorias.save(c);
    }

    /** Lista base de un club nuevo. */
    @Transactional
    public void sembrarPorDefecto() {
        for (String nombre : BASE) {
            CategoriaGasto c = new CategoriaGasto();
            c.setNombre(nombre);
            c.setActiva(Boolean.TRUE);
            categorias.save(c);
        }
    }

    /** Nombres por id (para mostrar en otros modulos). */
    @Transactional(readOnly = true)
    public Map<Integer, String> nombres() {
        Map<Integer, String> m = new HashMap<>();
        categorias.findAll().forEach(c -> m.put(c.getId(), c.getNombre()));
        return m;
    }
}
