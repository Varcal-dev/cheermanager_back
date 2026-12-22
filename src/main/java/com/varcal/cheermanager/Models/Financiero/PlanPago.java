package com.varcal.cheermanager.Models.Financiero;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@Entity
@Table(name = "planes_pago")
public class PlanPago {
    /** Club (tenant): Hibernate lo asigna solo al guardar y filtra por el toda consulta HQL/JPA. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, length = 100)
    private String nombre;

    @ManyToOne
    @JoinColumn(name = "tipo_plan_id", nullable = false)
    private TipoPlanPago tipoPlan;

    @Column(columnDefinition = "TEXT")
    private String descripcion;

    @Column(name = "valor_mensual", precision = 10, scale = 2, nullable = false)
    private BigDecimal valorMensual;

    @Column(name = "descuento_porcentaje", precision = 5, scale = 2)
    private BigDecimal descuentoPorcentaje;

    @Column(name = "sesiones_semanales")
    private Integer sesionesSemanales;

    @Column(nullable = false)
    private Boolean activo = true;

    @Column(name = "fecha_vigencia_inicio", nullable = false)
    private LocalDate fechaVigenciaInicio;

    @Column(name = "fecha_vigencia_fin")
    private LocalDate fechaVigenciaFin;

    /** true si el plan se puede usar en esa fecha: activo y dentro de su vigencia (las fechas son opcionales). */
    public boolean vigenteEn(LocalDate fecha) {
        if (Boolean.FALSE.equals(activo)) {
            return false;
        }
        if (fechaVigenciaInicio != null && fecha.isBefore(fechaVigenciaInicio)) {
            return false;
        }
        return fechaVigenciaFin == null || !fecha.isAfter(fechaVigenciaFin);
    }
}