package com.varcal.cheermanager.repository.Gastos;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Gastos.PagoAplicacion;

public interface PagoAplicacionRepository extends JpaRepository<PagoAplicacion, Integer> {

    List<PagoAplicacion> findByPagoId(Integer pagoId);

    List<PagoAplicacion> findByObligacionIdOrderByIdAsc(Integer obligacionId);

    @Query("select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.obligacionId = :obligacionId and a.anulada = false")
    BigDecimal aplicadoAObligacion(@Param("obligacionId") Integer obligacionId);

    @Query("select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.pagoId = :pagoId and a.anulada = false")
    BigDecimal aplicadoDePago(@Param("pagoId") Integer pagoId);

    /** [obligacionId, aplicado] de varias obligaciones a la vez (evita una consulta por fila del listado). */
    @Query("select a.obligacionId, sum(a.monto) from PagoAplicacion a where a.anulada = false and a.obligacionId in :ids group by a.obligacionId")
    List<Object[]> aplicadoPorObligacion(@Param("ids") Collection<Integer> ids);

    /** [pagoId, aplicado] de varios pagos a la vez. */
    @Query("select a.pagoId, sum(a.monto) from PagoAplicacion a where a.anulada = false and a.pagoId in :ids group by a.pagoId")
    List<Object[]> aplicadoPorPago(@Param("ids") Collection<Integer> ids);
}
