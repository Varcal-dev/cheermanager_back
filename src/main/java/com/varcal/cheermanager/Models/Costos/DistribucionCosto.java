package com.varcal.cheermanager.Models.Costos;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Linea del reparto de un gasto (OBLIGACION) o de una plantilla recurrente (RECURRENTE) entre centros de costo. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "distribuciones_costo")
public class DistribucionCosto {
    public static final String OBLIGACION = "OBLIGACION";
    public static final String RECURRENTE = "RECURRENTE";
    /** Reparto (foto fija) de una factura emitida entre centros de costo. */
    public static final String FACTURA = "FACTURA";

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "entidad_tipo", nullable = false, length = 12)
    private String entidadTipo;

    @Column(name = "entidad_id", nullable = false)
    private Integer entidadId;

    @Column(name = "centro_id", nullable = false)
    private Integer centroId;

    @Column(name = "porcentaje", nullable = false, precision = 7, scale = 4)
    private BigDecimal porcentaje;

    @Column(name = "valor", precision = 15, scale = 2)
    private BigDecimal valor;
}
