package com.varcal.cheermanager.Models.Gastos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Plantilla que genera la obligacion de cada periodo. Un cambio aplica solo a los periodos aun no generados. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "gastos_recurrentes")
public class GastoRecurrente {
    public static final java.util.List<Integer> FRECUENCIAS = java.util.List.of(1, 2, 3, 6, 12);

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "tercero_id", nullable = false)
    private Integer terceroId;

    @Column(name = "categoria_id")
    private Integer categoriaId;

    @Column(name = "concepto", nullable = false, length = 200)
    private String concepto;

    @Column(name = "subtotal", nullable = false, precision = 15, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "iva", nullable = false, precision = 15, scale = 2)
    private BigDecimal iva = BigDecimal.ZERO;

    @Column(name = "retenciones", nullable = false, precision = 15, scale = 2)
    private BigDecimal retenciones = BigDecimal.ZERO;

    @Column(name = "tipo_soporte", nullable = false, length = 25)
    private String tipoSoporte;

    @Column(name = "cada_meses", nullable = false, columnDefinition = "TINYINT")
    private Integer cadaMeses = 1;

    @Column(name = "dia_mes", nullable = false, columnDefinition = "TINYINT")
    private Integer diaMes = 1;

    @Column(name = "dias_para_pagar", nullable = false)
    private Integer diasParaPagar = 0;

    /** Primer periodo: se toma el mes de esta fecha. */
    @Column(name = "desde", nullable = false)
    private LocalDate desde;

    @Column(name = "hasta")
    private LocalDate hasta;

    @Column(name = "requiere_aprobacion", nullable = false)
    private Boolean requiereAprobacion = Boolean.FALSE;

    @Column(name = "activa", nullable = false)
    private Boolean activa = Boolean.TRUE;

    @Column(name = "creado_por")
    private Integer creadoPor;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
