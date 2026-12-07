package com.varcal.cheermanager.Models.Costos;

import java.math.BigDecimal;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Presupuesto de un mes (AAAA-MM) para una categoria de gasto y, opcionalmente, un centro de costo (F2 2.4). */
@Data
@NoArgsConstructor
@Entity
@Table(name = "presupuestos_gasto")
public class PresupuestoGasto {
    /** Valor de centro_id cuando el presupuesto es de toda la categoria. */
    public static final int SIN_CENTRO = 0;

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "periodo", nullable = false, length = 7)
    private String periodo;

    @Column(name = "categoria_id", nullable = false)
    private Integer categoriaId;

    @Column(name = "centro_id", nullable = false)
    private Integer centroId = SIN_CENTRO;

    @Column(name = "monto", nullable = false, precision = 15, scale = 2)
    private BigDecimal monto;
}
