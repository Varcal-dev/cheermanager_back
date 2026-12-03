package com.varcal.cheermanager.repository.Gastos;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;

public interface CategoriaGastoRepository extends JpaRepository<CategoriaGasto, Integer> {
    List<CategoriaGasto> findAllByOrderByNombreAsc();
    Optional<CategoriaGasto> findByNombreIgnoreCase(String nombre);
    List<CategoriaGasto> findByPadreId(Integer padreId);
}
