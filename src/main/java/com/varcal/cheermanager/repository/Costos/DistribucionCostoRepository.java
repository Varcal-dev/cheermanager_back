package com.varcal.cheermanager.repository.Costos;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.varcal.cheermanager.Models.Costos.DistribucionCosto;

public interface DistribucionCostoRepository extends JpaRepository<DistribucionCosto, Integer> {
    List<DistribucionCosto> findByEntidadTipoAndEntidadIdOrderByIdAsc(String entidadTipo, Integer entidadId);

    /** [centroId, suma de valor] del reparto de las facturas NO anuladas emitidas en el rango. */
    @org.springframework.data.jpa.repository.Query("SELECT d.centroId, SUM(d.valor) FROM DistribucionCosto d, Factura f "
            + "WHERE d.entidadTipo = 'FACTURA' AND d.entidadId = f.id AND f.anulada = false "
            + "AND f.fechaEmision BETWEEN :desde AND :hasta GROUP BY d.centroId")
    List<Object[]> ingresoPorCentro(@org.springframework.data.repository.query.Param("desde") java.time.LocalDate desde,
            @org.springframework.data.repository.query.Param("hasta") java.time.LocalDate hasta);

    /** [centroId, suma de valor] del reparto de los gastos NO anulados emitidos en el rango. */
    @org.springframework.data.jpa.repository.Query("SELECT d.centroId, SUM(d.valor) FROM DistribucionCosto d, Obligacion o "
            + "WHERE d.entidadTipo = 'OBLIGACION' AND d.entidadId = o.id AND o.anulada = false AND o.estadoAprobacion <> 'PENDIENTE' "
            + "AND o.fechaEmision BETWEEN :desde AND :hasta GROUP BY d.centroId")
    List<Object[]> costoPorCentro(@org.springframework.data.repository.query.Param("desde") java.time.LocalDate desde,
            @org.springframework.data.repository.query.Param("hasta") java.time.LocalDate hasta);

    /** [categoriaId (puede ser null), centroId, suma de valor] del reparto de los gastos NO anulados emitidos en el rango. */
    @org.springframework.data.jpa.repository.Query("SELECT o.categoriaId, d.centroId, SUM(d.valor) FROM DistribucionCosto d, Obligacion o "
            + "WHERE d.entidadTipo = 'OBLIGACION' AND d.entidadId = o.id AND o.anulada = false AND o.estadoAprobacion <> 'PENDIENTE' "
            + "AND o.fechaEmision BETWEEN :desde AND :hasta GROUP BY o.categoriaId, d.centroId")
    List<Object[]> realPorCategoriaYCentro(@org.springframework.data.repository.query.Param("desde") java.time.LocalDate desde,
            @org.springframework.data.repository.query.Param("hasta") java.time.LocalDate hasta);
}
