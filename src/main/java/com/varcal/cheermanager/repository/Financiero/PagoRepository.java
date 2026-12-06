package com.varcal.cheermanager.repository.Financiero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Pago;

public interface PagoRepository extends JpaRepository<Pago, Integer> {

    List<Pago> findByFacturaId(Integer facturaId);

    /** Pago del club (filtrado por @TenantId) creado con esa clave de idempotencia, si existe (V48). */
    Optional<Pago> findByClaveIdempotencia(String claveIdempotencia);

    // Id de la factura de un pago SIN cargar el pago: permite bloquear la factura antes de leerlo.
    @Query("SELECT p.factura.id FROM Pago p WHERE p.id = :id")
    Optional<Integer> buscarFacturaId(@Param("id") Integer id);

    List<Pago> findByEstado(EstadoPago estado);

    @Query("SELECT COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.factura.id = :facturaId AND p.estado = 'Pagado'")
    BigDecimal sumarMontoPagadoPorFactura(@Param("facturaId") Integer facturaId);

    // Suma pagada de VARIAS facturas en una sola consulta (evita una SUM por factura al listar).
    @Query("SELECT p.factura.id, COALESCE(SUM(p.monto), 0) FROM Pago p "
            + "WHERE p.estado = 'Pagado' AND p.factura.id IN :ids GROUP BY p.factura.id")
    List<Object[]> sumarPagadoPorFacturas(@Param("ids") Collection<Integer> ids);

    /** Mapa facturaId -> total pagado (las facturas sin pagos no aparecen: usa getOrDefault con cero). */
    default Map<Integer, BigDecimal> pagadoPorFacturas(Collection<Integer> ids) {
        Map<Integer, BigDecimal> resultado = new HashMap<>();
        List<Integer> lista = new ArrayList<>(new LinkedHashSet<>(ids));
        for (int i = 0; i < lista.size(); i += 1000) { // lotes de 1000 para no armar un IN gigante
            for (Object[] fila : sumarPagadoPorFacturas(lista.subList(i, Math.min(i + 1000, lista.size())))) {
                BigDecimal suma = fila[1] instanceof BigDecimal b ? b : new BigDecimal(fila[1].toString());
                resultado.put((Integer) fila[0], suma);
            }
        }
        return resultado;
    }

    @Query("SELECT p FROM Pago p WHERE p.factura.persona.id = :personaId ORDER BY p.fecha DESC")
    List<Pago> findByPersonaId(@Param("personaId") Integer personaId);

    @Query("SELECT COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.estado = 'Pagado'")
    BigDecimal sumarTotalRecaudado();

    // ---- Pantalla de Pagos: listado paginado con filtros y totales ----
    // Mismas convenciones que FacturaRepository.buscarPagina: los parametros nunca van null (el Service pone valores
    // por defecto) y el estado se compara con literales ya usados arriba, no con un enum como parametro.
    String FILTRO_PAGINA = " WHERE p.fecha BETWEEN :desde AND :hasta "
            + "AND (:q = '' OR LOWER(f.numeroFactura) LIKE LOWER(CONCAT('%', :q, '%')) "
            + "     OR LOWER(CONCAT(pe.nombre, ' ', pe.apellidos)) LIKE LOWER(CONCAT('%', :q, '%'))) "
            + "AND (:estado = 'TODOS' "
            + "  OR (:estado = 'PAGADO' AND p.estado = 'Pagado') "
            + "  OR (:estado = 'PENDIENTE' AND p.estado = 'Pendiente') "
            + "  OR (:estado = 'VENCIDO' AND p.estado = 'Vencido') "
            + "  OR (:estado = 'ANULADO' AND p.estado = 'Anulado')) ";

    @Query(value = "SELECT p FROM Pago p JOIN FETCH p.factura f JOIN FETCH f.persona pe "
            + "JOIN FETCH p.tipoPago JOIN FETCH p.metodoPago" + FILTRO_PAGINA + "ORDER BY p.fecha DESC, p.id DESC",
           countQuery = "SELECT COUNT(p) FROM Pago p JOIN p.factura f JOIN f.persona pe" + FILTRO_PAGINA)
    Page<Pago> buscarPagina(@Param("q") String q,
                            @Param("estado") String estado,
                            @Param("desde") LocalDate desde,
                            @Param("hasta") LocalDate hasta,
                            Pageable pageable);

    // Parte YA PAGADA de las facturas vigentes con saldo: junto con FacturaRepository.sumarTotalFacturasConSaldo da el
    // saldo pendiente total (suma de total - pagado de las facturas con saldo > 0).
    @Query("SELECT COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.estado = 'Pagado' AND p.factura.anulada = false "
            + "AND p.factura.total > (SELECT COALESCE(SUM(p2.monto), 0) FROM Pago p2 "
            + "WHERE p2.factura = p.factura AND p2.estado = 'Pagado')")
    BigDecimal sumarPagadoEnFacturasConSaldo();

    // Nuevo: recaudo dentro de un rango de fechas — base del KPI de
    // "recaudo del mes" y de la tendencia de los últimos meses en el
    // dashboard de Finanzas.
    @Query("SELECT COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.estado = 'Pagado' AND p.fecha BETWEEN :desde AND :hasta")
    BigDecimal sumarMontoPagadoEnRango(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    // ---- Caja (V15): lo recaudado un dia, por metodo y por tipo; pendientes y anulados del dia ----
    @Query("SELECT p.metodoPago.metodo, COUNT(p), COALESCE(SUM(p.monto), 0) FROM Pago p "
            + "WHERE p.fecha = :fecha AND p.estado = 'Pagado' GROUP BY p.metodoPago.metodo ORDER BY p.metodoPago.metodo")
    List<Object[]> resumenPagadoPorMetodo(@Param("fecha") LocalDate fecha);

    @Query("SELECT p.tipoPago.tipo, COUNT(p), COALESCE(SUM(p.monto), 0) FROM Pago p "
            + "WHERE p.fecha = :fecha AND p.estado = 'Pagado' GROUP BY p.tipoPago.tipo ORDER BY p.tipoPago.tipo")
    List<Object[]> resumenPagadoPorTipo(@Param("fecha") LocalDate fecha);

    @Query("SELECT COUNT(p), COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.fecha = :fecha AND p.estado = 'Pendiente'")
    List<Object[]> resumenPendientes(@Param("fecha") LocalDate fecha);

    @Query("SELECT COUNT(p), COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.fecha = :fecha AND p.estado = 'Anulado'")
    List<Object[]> resumenAnulados(@Param("fecha") LocalDate fecha);

    // ---- Conciliacion (V15): pagos confirmados que no son en efectivo ----
    @Query("SELECT p FROM Pago p WHERE p.estado = 'Pagado' AND p.fecha BETWEEN :desde AND :hasta "
            + "AND LOWER(p.metodoPago.metodo) <> 'efectivo' ORDER BY p.fecha DESC, p.id DESC")
    List<Pago> findNoEfectivoPagadosEnRango(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** Lo ya cobrado (pagos confirmados) de las facturas no anuladas emitidas en el rango. */
    @Query("SELECT COALESCE(SUM(p.monto), 0) FROM Pago p WHERE p.estado = 'Pagado' AND p.factura.anulada = false "
            + "AND p.factura.fechaEmision BETWEEN :desde AND :hasta")
    BigDecimal recaudadoDeFacturasEmitidas(@Param("desde") java.time.LocalDate desde, @Param("hasta") java.time.LocalDate hasta);
}
