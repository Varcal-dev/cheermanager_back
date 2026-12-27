package com.varcal.cheermanager.repository.Evaluaciones;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Evaluaciones.TryoutCandidato;

public interface TryoutCandidatoRepository extends JpaRepository<TryoutCandidato, Integer> {
    List<TryoutCandidato> findByPlantillaIdAndFecha(Integer plantillaId, LocalDate fecha);

    boolean existsByPlantillaIdAndInteresadoIdAndFecha(Integer plantillaId, Integer interesadoId, LocalDate fecha);
}
