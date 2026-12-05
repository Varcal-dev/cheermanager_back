package com.varcal.cheermanager.repository.Costos;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Costos.DistribucionCosto;

public interface DistribucionCostoRepository extends JpaRepository<DistribucionCosto, Integer> {
    List<DistribucionCosto> findByEntidadTipoAndEntidadIdOrderByIdAsc(String entidadTipo, Integer entidadId);
}
