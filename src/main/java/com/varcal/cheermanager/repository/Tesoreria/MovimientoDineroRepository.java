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

    /**
     * Neto vigente de los movimientos MANUALES (egresos y traslados) que tocaron cuentas de efectivo ese dia, por clase:
     * filas [clase, neto] con neto = ingresos - egresos. Lo usa el cierre de caja.
     */
    @Query("select m.clase, sum(case when m.tipo = 'INGRESO' then m.monto else -m.monto end) "
            + "from MovimientoDinero m where m.fecha = :fecha and m.anulado = false "
            + "and m.clase in ('EGRESO', 'TRASLADO') "
            + "and m.cuentaId in (select c.id from CuentaDinero c where c.tipo = 'EFECTIVO') group by m.clase")
    List<Object[]> netoManualEfectivo(@Param("fecha") LocalDate fecha);

    @Query("select m from MovimientoDinero m where (:cuentaId is null or m.cuentaId = :cuentaId) "
            + "and m.fecha >= :desde and m.fecha <= :hasta order by m.fecha desc, m.id desc")
    Page<MovimientoDinero> buscar(@Param("cuentaId") Integer cuentaId, @Param("desde") LocalDate desde,
                                  @Param("hasta") LocalDate hasta, Pageable pageable);
}
