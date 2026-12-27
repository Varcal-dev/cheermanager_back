package com.varcal.cheermanager.repository.Gastos;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Gastos.Obligacion;

public interface ObligacionRepository extends JpaRepository<Obligacion, Integer> {

    /** Bloqueo pesimista: serializa los pagos simultaneos sobre la MISMA obligacion (como en FacturaRepository). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Obligacion o where o.id = :id")
    Optional<Obligacion> findByIdForUpdate(@Param("id") Integer id);

    /**
     * Listado con filtros. estado: '' (todos), PENDIENTE, PARCIAL (ambos vigentes), POR_APROBAR, PAGADA, VENCIDA (con saldo y vencida) o ANULADA; el estado sale de las
     * aplicaciones vigentes, no de un campo digitado. terceroId 0 = todos.
     */
    @Query("select o from Obligacion o where (:terceroId = 0 or o.terceroId = :terceroId) "
            + "and (:q = '' or lower(o.concepto) like concat('%', :q, '%')) "
            + "and (:estado = '' "
            + " or (:estado = 'ANULADA' and o.anulada = true) "
            + " or (:estado = 'POR_APROBAR' and o.anulada = false and o.estadoAprobacion = 'PENDIENTE') "
            + " or (o.anulada = false and o.estadoAprobacion = 'APROBADA' and ("
            + "   (:estado = 'PENDIENTE' and o.fechaVencimiento >= :hoy and (select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.obligacionId = o.id and a.anulada = false) = 0) "
            + "   or (:estado = 'PARCIAL' and o.fechaVencimiento >= :hoy and (select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.obligacionId = o.id and a.anulada = false) > 0 "
            + "       and (select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.obligacionId = o.id and a.anulada = false) < o.total) "
            + "   or (:estado = 'PAGADA' and (select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.obligacionId = o.id and a.anulada = false) >= o.total) "
            + "   or (:estado = 'VENCIDA' and o.fechaVencimiento < :hoy "
            + "       and (select coalesce(sum(a.monto), 0) from PagoAplicacion a where a.obligacionId = o.id and a.anulada = false) < o.total)))) "
            + "order by o.fechaVencimiento asc, o.id desc")
    Page<Obligacion> buscar(@Param("terceroId") Integer terceroId, @Param("q") String q, @Param("estado") String estado,
                            @Param("hoy") LocalDate hoy, Pageable pageable);

    boolean existsByRecurrenteIdAndPeriodo(Integer recurrenteId, String periodo);

    /** Ultimo periodo (YYYY-MM) generado de una plantilla; null si aun no hay. */
    @Query("select max(o.periodo) from Obligacion o where o.recurrenteId = :recurrenteId")
    String ultimoPeriodo(@Param("recurrenteId") Integer recurrenteId);

    /** Obligaciones con saldo de un tercero, las mas antiguas primero (para pagarlas en orden). */
    @Query("select o from Obligacion o where o.terceroId = :terceroId and o.anulada = false order by o.fechaVencimiento asc, o.id asc")
    List<Obligacion> vigentesDeTercero(@Param("terceroId") Integer terceroId);

    @Query("select count(o) from Obligacion o where o.anulada = false and o.estadoAprobacion = 'PENDIENTE' "
            + "and o.fechaEmision >= :desde and o.fechaEmision <= :hasta")
    long contarPorAprobar(@Param("desde") java.time.LocalDate desde, @Param("hasta") java.time.LocalDate hasta);

    @Query("select count(o) from Obligacion o where o.anulada = false and o.tipoSoporte = 'SIN_SOPORTE' "
            + "and o.fechaEmision >= :desde and o.fechaEmision <= :hasta")
    long contarSinSoporte(@Param("desde") java.time.LocalDate desde, @Param("hasta") java.time.LocalDate hasta);

    /** Gastos del mes por fecha de emision, incluidos los anulados (el paquete los marca). */
    @Query("select o from Obligacion o where o.fechaEmision between :desde and :hasta order by o.fechaEmision asc, o.id asc")
    List<Obligacion> delMes(@Param("desde") java.time.LocalDate desde, @Param("hasta") java.time.LocalDate hasta);

    @org.springframework.data.jpa.repository.Query("SELECT COALESCE(SUM(o.total), 0) FROM Obligacion o WHERE o.anulada = false AND o.estadoAprobacion <> 'PENDIENTE' AND o.fechaEmision BETWEEN :desde AND :hasta")
    java.math.BigDecimal totalEmitido(@org.springframework.data.repository.query.Param("desde") java.time.LocalDate desde,
            @org.springframework.data.repository.query.Param("hasta") java.time.LocalDate hasta);

    /** [categoriaId (puede ser null), suma del total] de los gastos NO anulados y ya aprobados (no "por aprobar") emitidos en el rango. */
    @org.springframework.data.jpa.repository.Query("SELECT o.categoriaId, SUM(o.total) FROM Obligacion o WHERE o.anulada = false AND o.estadoAprobacion <> 'PENDIENTE' "
            + "AND o.fechaEmision BETWEEN :desde AND :hasta GROUP BY o.categoriaId")
    java.util.List<Object[]> realPorCategoria(@org.springframework.data.repository.query.Param("desde") java.time.LocalDate desde,
            @org.springframework.data.repository.query.Param("hasta") java.time.LocalDate hasta);
}
