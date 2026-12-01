package com.varcal.cheermanager.repository.Inventario;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Inventario.Venta;

import jakarta.persistence.LockModeType;

public interface VentaRepository extends JpaRepository<Venta, Integer> {
    List<Venta> findByFechaBetweenOrderByFechaDesc(LocalDate desde, LocalDate hasta);

    /** Para reportes e ingresos: las ventas anuladas no cuentan. */
    List<Venta> findByFechaBetweenAndAnuladaFalseOrderByFechaDesc(LocalDate desde, LocalDate hasta);

    /** Bloquea la venta: evita que dos anulaciones simultaneas devuelvan el stock dos veces. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Venta v where v.id = :id")
    Optional<Venta> findByIdForUpdate(@Param("id") Integer id);
    List<Venta> findByPersonaIdOrderByFechaDesc(Integer personaId);

    // ---- Ventas a externos (sin persona ni factura): su total es el dinero cobrado, ver VentasExternas ----

    /** Vigentes de una fecha: [metodo guardado, cantidad, total]. */
    @Query("select v.metodoPago, count(v), coalesce(sum(v.total), 0) from Venta v "
            + "where v.fecha = :fecha and v.persona is null and v.factura is null and v.anulada = false "
            + "group by v.metodoPago")
    List<Object[]> externasPorMetodo(@Param("fecha") LocalDate fecha);

    /** Anuladas de una fecha: una sola fila [cantidad, total]. */
    @Query("select count(v), coalesce(sum(v.total), 0) from Venta v "
            + "where v.fecha = :fecha and v.persona is null and v.factura is null and v.anulada = true")
    List<Object[]> externasAnuladas(@Param("fecha") LocalDate fecha);

    /** Total vigente entre dos fechas (incluidas). */
    @Query("select coalesce(sum(v.total), 0) from Venta v where v.fecha between :desde and :hasta "
            + "and v.persona is null and v.factura is null and v.anulada = false")
    BigDecimal sumarExternasEnRango(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);
}