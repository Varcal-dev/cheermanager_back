package com.varcal.cheermanager.repository.Personas;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Personas.VinculoPersonal;

public interface VinculoPersonalRepository extends JpaRepository<VinculoPersonal, Integer> {
    List<VinculoPersonal> findAllByOrderByVigenteDesdeDesc();

    List<VinculoPersonal> findByEntrenadorIdOrderByVigenteDesdeDesc(Integer entrenadorId);
}
