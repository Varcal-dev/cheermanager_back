package com.varcal.cheermanager.repository.Evaluaciones.Habilidades;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Evaluaciones.Habilidades.EvaluacionHabilidad;

public interface EvaluacionHabilidadRepository extends JpaRepository<EvaluacionHabilidad, Integer> {
    @org.springframework.data.jpa.repository.Query("select e from EvaluacionHabilidad e where e.deportista.id = :deportistaId and e.habilidad.id = :habilidadId and e.anulada = false order by e.fecha desc, e.id desc")
    List<EvaluacionHabilidad> findByDeportistaIdAndHabilidadIdOrderByFechaDescIdDesc(@org.springframework.data.repository.query.Param("deportistaId") Integer deportistaId, @org.springframework.data.repository.query.Param("habilidadId") Integer habilidadId);

    /** Evaluaciones vigentes (no anuladas) de una habilidad de un deportista, de la mas antigua a la mas reciente. */
    @org.springframework.data.jpa.repository.Query("select e from EvaluacionHabilidad e where e.deportista.id = :deportistaId and e.habilidad.id = :habilidadId and e.anulada = false order by e.fecha asc, e.id asc")
    List<EvaluacionHabilidad> vigentes(@org.springframework.data.repository.query.Param("deportistaId") Integer deportistaId, @org.springframework.data.repository.query.Param("habilidadId") Integer habilidadId);

    /** Todas las evaluaciones del club, de la mas antigua a la mas reciente (ranking de habilidades aprendidas, C12). */
    @org.springframework.data.jpa.repository.Query("select e from EvaluacionHabilidad e where e.anulada = false order by e.fecha asc, e.id asc")
    List<EvaluacionHabilidad> findAllByOrderByFechaAscIdAsc();

    /** Evaluaciones de UN deportista, de la mas antigua a la mas reciente (perfil del deportista: habilidades aprendidas por mes). */
    @org.springframework.data.jpa.repository.Query("select e from EvaluacionHabilidad e where e.deportista.id = :deportistaId and e.anulada = false order by e.fecha asc, e.id asc")
    List<EvaluacionHabilidad> findByDeportistaIdOrderByFechaAscIdAsc(@org.springframework.data.repository.query.Param("deportistaId") Integer deportistaId);
}
