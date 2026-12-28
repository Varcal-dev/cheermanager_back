package com.varcal.cheermanager.Service.Org_dep;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.varcal.cheermanager.DTO.Org_dep.CategoriaNivelDTO;
import com.varcal.cheermanager.DTO.Org_dep.NivelDetalleDTO;
import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.Nivel;
import com.varcal.cheermanager.repository.Org_dep.CategoriaNivelRepository;
import com.varcal.cheermanager.repository.Org_dep.EstadoCategoriaNivelRepository;
import com.varcal.cheermanager.repository.Org_dep.NivelRepository;

@Service
public class NivelService {

    @Autowired
    private NivelRepository nivelRepository;

    @Autowired
    private CategoriaNivelRepository categoriaNivelRepository;

    @Autowired(required = false)
    private com.varcal.cheermanager.repository.Personas.DeportistaRepository deportistaRepository;

    @SuppressWarnings("unused")
    @Autowired
    private EstadoCategoriaNivelRepository estadoCategoriaNivelRepository;

    // Crear nivel
    public Nivel crearNivel(Nivel nivel) {
        String nombre = nombreValido(nivel.getNombre());
        if (nivelRepository.existsByNombreIgnoreCase(nombre)) {
            throw new IllegalStateException("Ya existe un nivel llamado '" + nombre + "'.");
        }
        nivel.setNombre(nombre);
        return nivelRepository.save(nivel);
    }

    private static String nombreValido(String n) {
        if (n == null || n.isBlank()) {
            throw new IllegalArgumentException("El nombre del nivel es obligatorio.");
        }
        return n.trim();
    }

    // Obtener todos los niveles
    public List<Nivel> obtenerTodosLosNiveles() {
        return nivelRepository.findAll();
    }

    // Obtener un nivel por su ID
    public Nivel obtenerNivelPorId(Integer id) {
        return nivelRepository.findById(id).orElseThrow(() ->
                new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Nivel no encontrado"));
    }

    // Actualizar un nivel
    public Nivel actualizarNivel(Integer id, Nivel nivelActualizado) {
        Nivel nivelExistente = obtenerNivelPorId(id);
        String nombre = nombreValido(nivelActualizado.getNombre());
        if (nivelRepository.existsByNombreIgnoreCaseAndIdNot(nombre, id)) {
            throw new IllegalStateException("Ya existe otro nivel llamado '" + nombre + "'.");
        }
        nivelExistente.setNombre(nombre);
        return nivelRepository.save(nivelExistente);
    }

    // Eliminar un nivel
    public void eliminarNivel(Integer id) {
        Nivel nivelExistente = obtenerNivelPorId(id);
        if (categoriaNivelRepository.existsByNivelId(id)) {
            throw new IllegalStateException("No se puede eliminar el nivel '" + nivelExistente.getNombre()
                    + "': tiene categorías. Elimina o mueve primero sus categorías.");
        }
        if (deportistaRepository != null && deportistaRepository.existsByNivelActualId(id)) {
            throw new IllegalStateException("No se puede eliminar el nivel '" + nivelExistente.getNombre()
                    + "': hay deportistas que lo tienen como nivel actual.");
        }
        nivelRepository.delete(nivelExistente);
    }

    public List<NivelDetalleDTO> obtenerNivelesDetallado() {
        List<Nivel> niveles = nivelRepository.findAll();

        return niveles.stream().map(nivel -> {
            NivelDetalleDTO dto = new NivelDetalleDTO();
            dto.setId(nivel.getId());
            dto.setNombre(nivel.getNombre());

            List<CategoriaNivel> categorias = categoriaNivelRepository.findByNivelId(nivel.getId());

            List<CategoriaNivelDTO> categoriasDTO = categorias.stream().map(cat -> {
                CategoriaNivelDTO catDto = new CategoriaNivelDTO();
                catDto.setId(cat.getId());
                catDto.setNombre(cat.getNombre());
                catDto.setDivision(cat.getDivision().getNombre());
                catDto.setAñoNacimientoMin(cat.getAñoNacimientoMin());
                catDto.setAñoNacimientoMax(cat.getAñoNacimientoMax());
                catDto.setCantidadMin(cat.getCantidadMin());
                catDto.setCantidadMax(cat.getCantidadMax());
                return catDto;
            }).toList();

            dto.setCategorias(categoriasDTO);
            return dto;
        }).toList();
    }

}