package com.varcal.cheermanager.Models.Gastos;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A que obligacion se aplico cuanto de un pago. Al anular el pago sus aplicaciones quedan anuladas. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "pagos_aplicaciones")
public class PagoAplicacion {
    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "pago_id", nullable = false)
    private Integer pagoId;

    @Column(name = "obligacion_id", nullable = false)
    private Integer obligacionId;

    @Column(name = "monto", nullable = false, precision = 15, scale = 2)
    private BigDecimal monto;

    @Column(name = "anulada", nullable = false)
    private Boolean anulada = Boolean.FALSE;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
