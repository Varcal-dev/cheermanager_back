package com.varcal.cheermanager.repository.Costos;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Costos.PresupuestoGasto;

public interface PresupuestoGastoRepository extends JpaRepository<PresupuestoGasto, Integer> {
    /** Meses entre dos periodos AAAA-MM (el formato ordena igual como texto que como fecha). */
    List<PresupuestoGasto> findByPeriodoBetweenOrderByPeriodoAscCategoriaIdAscCentroIdAsc(String desde, String hasta);

    List<PresupuestoGasto> findByPeriodo(String periodo);

    Optional<PresupuestoGasto> findByPeriodoAndCategoriaIdAndCentroId(String periodo, Integer categoriaId, Integer centroId);
}
