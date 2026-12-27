package com.varcal.cheermanager.Models.Evaluaciones.Rutina;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Deduccion del cierre de una rutina (caidas, seguridad, tiempo...): se resta sobre la escala de 100. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "evaluacion_rutina_deducciones")
public class EvaluacionRutinaDeduccion {
    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "evaluacion_rutina_id", nullable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    @lombok.ToString.Exclude
    @lombok.EqualsAndHashCode.Exclude
    private EvaluacionRutina evaluacionRutina;

    @Column(name = "tipo", nullable = false, length = 20)
    private String tipo;

    @Column(name = "descripcion", length = 200)
    private String descripcion;

    @Column(name = "cantidad", nullable = false)
    private Integer cantidad;

    @Column(name = "puntos_unitarios", nullable = false, precision = 6, scale = 2)
    private BigDecimal puntosUnitarios;

    @Column(name = "total", nullable = false, precision = 6, scale = 2)
    private BigDecimal total;
}
