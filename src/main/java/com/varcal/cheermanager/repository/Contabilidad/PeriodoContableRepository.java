package com.varcal.cheermanager.repository.Contabilidad;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.varcal.cheermanager.Models.Contabilidad.PeriodoContable;

public interface PeriodoContableRepository extends JpaRepository<PeriodoContable, Integer> {
    Optional<PeriodoContable> findByPeriodo(String periodo);

    /** Bloquea la fila para que entregar y reabrir no se crucen. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PeriodoContable p where p.periodo = :periodo")
    Optional<PeriodoContable> findByPeriodoForUpdate(@Param("periodo") String periodo);

    List<PeriodoContable> findAllByOrderByPeriodoDesc();
}
