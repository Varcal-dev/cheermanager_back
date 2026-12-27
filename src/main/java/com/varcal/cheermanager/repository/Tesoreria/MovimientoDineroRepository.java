package com.varcal.cheermanager.repository.Tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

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

    /** Bloquea la fila: conciliar y anular un movimiento no pueden cruzarse. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MovimientoDinero m where m.id = :id")
    Optional<MovimientoDinero> findByIdForUpdate(@Param("id") Integer id);

    /**
     * Movimientos vigentes de cuentas que NO son efectivo que se concilian aqui (1.6). Los cobros de pagos se concilian
     * en el pago, por eso no entran. Orden estable por fecha e id.
     */
    @Query("select m from MovimientoDinero m where m.anulado = false and m.origenTipo <> 'PAGO' "
            + "and m.fecha >= :desde and m.fecha <= :hasta "
            + "and m.cuentaId in (select c.id from CuentaDinero c where c.tipo <> 'EFECTIVO') "
            + "order by m.fecha desc, m.id desc")
    List<MovimientoDinero> conciliablesEnRango(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    // ---- Flujo de caja (1.7): todos sin anulados ----

    /** Neto (ingresos - egresos) por cuenta de lo anterior a la fecha: filas [cuentaId, neto]. */
    @Query("select m.cuentaId, sum(case when m.tipo = 'INGRESO' then m.monto else -m.monto end) "
            + "from MovimientoDinero m where m.anulado = false and m.fecha < :antes group by m.cuentaId")
    List<Object[]> netoAntesDe(@Param("antes") LocalDate antes);

    /** Filas [cuentaId, tipo, clase, total] del rango. */
    @Query("select m.cuentaId, m.tipo, m.clase, sum(m.monto) from MovimientoDinero m "
            + "where m.anulado = false and m.fecha >= :desde and m.fecha <= :hasta group by m.cuentaId, m.tipo, m.clase")
    List<Object[]> totalesPorCuentaClase(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** Egresos que no son traslado, por categoria: filas [categoriaId (puede ser null), total]. */
    @Query("select m.categoriaId, sum(m.monto) from MovimientoDinero m where m.anulado = false and m.tipo = 'EGRESO' "
            + "and m.clase <> 'TRASLADO' and m.fecha >= :desde and m.fecha <= :hasta group by m.categoriaId")
    List<Object[]> egresosPorCategoria(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** Ingresos que no son traslado, por origen: filas [origenTipo, total]. */
    @Query("select m.origenTipo, sum(m.monto) from MovimientoDinero m where m.anulado = false and m.tipo = 'INGRESO' "
            + "and m.clase <> 'TRASLADO' and m.fecha >= :desde and m.fecha <= :hasta group by m.origenTipo")
    List<Object[]> cobrosPorOrigen(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** Todos los movimientos del mes (incluidos anulados y traslados), para el paquete del contador. */
    @Query("select m from MovimientoDinero m where m.fecha between :desde and :hasta order by m.fecha asc, m.id asc")
    List<MovimientoDinero> delMes(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** Si la cuenta ya tiene movimientos (vigentes o anulados): su saldo inicial, tipo y fecha de corte dejan de ser editables. */
    boolean existsByCuentaId(Integer cuentaId);
}
