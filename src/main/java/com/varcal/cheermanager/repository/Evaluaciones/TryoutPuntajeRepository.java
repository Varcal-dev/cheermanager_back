package com.varcal.cheermanager.repository.Evaluaciones;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Evaluaciones.TryoutPuntaje;

public interface TryoutPuntajeRepository extends JpaRepository<TryoutPuntaje, Integer> {
    List<TryoutPuntaje> findByCandidatoIdIn(Collection<Integer> candidatoIds);

    List<TryoutPuntaje> findByCandidatoId(Integer candidatoId);
}
