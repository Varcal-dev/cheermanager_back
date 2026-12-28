package com.varcal.cheermanager.Service.Org_dep;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.varcal.cheermanager.Models.Org_dep.Division;
import com.varcal.cheermanager.repository.Org_dep.DivisionRepository;

@Service
public class DivisionService {
    @Autowired
    private DivisionRepository divisionRepository;

    public List<Division> obtenerTodas() {
        return divisionRepository.findAll();
    }

    @Autowired
    private com.varcal.cheermanager.repository.Org_dep.CategoriaNivelRepository categoriaNivelRepository;

    public Division obtenerPorId(Integer id) {
        return divisionRepository.findById(id).orElseThrow(() ->
                new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "División no encontrada"));
    }

    private static String nombreValido(String n) {
        if (n == null || n.isBlank()) {
            throw new IllegalArgumentException("El nombre de la división es obligatorio.");
        }
        return n.trim();
    }

    public Division crear(Division division) {
        String nombre = nombreValido(division.getNombre());
        if (divisionRepository.existsByNombreIgnoreCase(nombre)) {
            throw new IllegalStateException("Ya existe una división llamada '" + nombre + "'.");
        }
        division.setNombre(nombre);
        return divisionRepository.save(division);
    }

    public Division actualizar(Integer id, Division divisionActualizada) {
        Division existente = obtenerPorId(id);
        String nombre = nombreValido(divisionActualizada.getNombre());
        if (divisionRepository.existsByNombreIgnoreCaseAndIdNot(nombre, id)) {
            throw new IllegalStateException("Ya existe otra división llamada '" + nombre + "'.");
        }
        existente.setNombre(nombre);
        return divisionRepository.save(existente);
    }

    public void eliminar(Integer id) {
        Division d = obtenerPorId(id);
        if (categoriaNivelRepository.existsByDivisionId(id)) {
            throw new IllegalStateException("No se puede eliminar la división '" + d.getNombre()
                    + "': tiene categorías. Elimina o mueve primero sus categorías.");
        }
        divisionRepository.deleteById(id);
    }
}