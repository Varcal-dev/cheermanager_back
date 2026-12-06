package com.varcal.cheermanager.repository.Personas;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Personas.HoraEntrenador;

public interface HoraEntrenadorRepository extends JpaRepository<HoraEntrenador, Integer> {
    List<HoraEntrenador> findByFechaBetweenOrderByFechaDescIdDesc(LocalDate desde, LocalDate hasta);

    /** Horas aun sin pagar de un entrenador en un rango (vista previa, sin bloqueo). */
    List<HoraEntrenador> findByEntrenadorIdAndFechaBetweenAndObligacionIdIsNullOrderByFechaAscIdAsc(Integer entrenadorId, LocalDate desde, LocalDate hasta);

    /** Las mismas horas con bloqueo: dos liquidaciones simultaneas no pueden pagar la misma hora. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select h from HoraEntrenador h where h.entrenadorId = :e and h.fecha between :d and :h "
            + "and h.obligacionId is null order by h.fecha, h.id")
    List<HoraEntrenador> libresParaLiquidar(@org.springframework.data.repository.query.Param("e") Integer entrenadorId,
            @org.springframework.data.repository.query.Param("d") LocalDate desde, @org.springframework.data.repository.query.Param("h") LocalDate hasta);

    /** Suelta las horas de un gasto anulado para que puedan volver a liquidarse. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update HoraEntrenador h set h.obligacionId = null, h.valorHora = null, h.vinculoId = null "
            + "where h.obligacionId = :o")
    int liberarDeObligacion(@org.springframework.data.repository.query.Param("o") Integer obligacionId);
}
