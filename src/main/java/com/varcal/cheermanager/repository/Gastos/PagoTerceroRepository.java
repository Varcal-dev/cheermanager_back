package com.varcal.cheermanager.repository.Gastos;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Gastos.PagoTercero;

public interface PagoTerceroRepository extends JpaRepository<PagoTercero, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PagoTercero p where p.id = :id")
    Optional<PagoTercero> findByIdForUpdate(@Param("id") Integer id);

    List<PagoTercero> findByTerceroIdOrderByFechaDescIdDesc(Integer terceroId);

    /** Pagos vigentes de un tercero, para calcular su saldo a favor. */
    List<PagoTercero> findByTerceroIdAndAnuladoFalse(Integer terceroId);

    @Query("select p from PagoTercero p where p.fecha between :desde and :hasta order by p.fecha asc, p.id asc")
    List<PagoTercero> delMes(@Param("desde") java.time.LocalDate desde, @Param("hasta") java.time.LocalDate hasta);
}
