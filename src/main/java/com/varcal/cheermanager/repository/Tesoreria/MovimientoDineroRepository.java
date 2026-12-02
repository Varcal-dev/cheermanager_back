package com.varcal.cheermanager.repository.Tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;

public interface MovimientoDineroRepository extends JpaRepository<MovimientoDinero, Integer> {
    Optional<MovimientoDinero> findByOrigenTipoAndOrigenId(String origenTipo, Integer origenId);

    /** Neto vigente (ingresos - egresos, sin anulados) por cuenta: filas [cuentaId, neto]. */
    @Query("select m.cuentaId, sum(case when m.tipo = 'INGRESO' then m.monto else -m.monto end) "
            + "from MovimientoDinero m where m.anulado = false group by m.cuentaId")
    List<Object[]> netoPorCuenta();

    @Query("select m from MovimientoDinero m where (:cuentaId is null or m.cuentaId = :cuentaId) "
            + "and m.fecha >= :desde and m.fecha <= :hasta order by m.fecha desc, m.id desc")
    Page<MovimientoDinero> buscar(@Param("cuentaId") Integer cuentaId, @Param("desde") LocalDate desde,
                                  @Param("hasta") LocalDate hasta, Pageable pageable);
}
