package com.varcal.cheermanager.repository.Costos;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Costos.CentroCosto;

public interface CentroCostoRepository extends JpaRepository<CentroCosto, Integer> {
    List<CentroCosto> findAllByOrderByNombreAsc();

    Optional<CentroCosto> findByNombreIgnoreCase(String nombre);

    Optional<CentroCosto> findFirstByTipoAndGrupoId(String tipo, Integer grupoId);

    Optional<CentroCosto> findFirstByTipoAndEventoId(String tipo, Integer eventoId);

    Optional<CentroCosto> findFirstByTipo(String tipo);

    boolean existsByTipo(String tipo);
}
