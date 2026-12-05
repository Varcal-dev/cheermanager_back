package com.varcal.cheermanager.repository.Gastos;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Gastos.Soporte;

public interface SoporteRepository extends JpaRepository<Soporte, Integer> {
    List<Soporte> findByEntidadTipoAndEntidadIdOrderByIdDesc(String entidadTipo, Integer entidadId);

    List<Soporte> findByEntidadTipoAndEntidadIdInOrderByIdAsc(String entidadTipo, java.util.Collection<Integer> entidadIds);
}
