package com.varcal.cheermanager.Models.Tesoreria;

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

/**
 * Entrada o salida de dinero de una cuenta. Hay uno por origen (PAGO, VIAJE_ABONO): al anular el origen se anula el
 * movimiento (queda registrado, pero no suma al saldo). El monto siempre es positivo; el tipo da el sentido.
 */
@Data
@NoArgsConstructor
@Entity
@Table(name = "movimientos_dinero")
public class MovimientoDinero {
    public static final String INGRESO = "INGRESO";
    public static final String EGRESO = "EGRESO";
    public static final String ORIGEN_PAGO = "PAGO";
    public static final String ORIGEN_VIAJE_ABONO = "VIAJE_ABONO";

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "cuenta_id", nullable = false)
    private Integer cuentaId;

    @Column(name = "tipo", nullable = false, length = 10)
    private String tipo;

    @Column(name = "monto", nullable = false, precision = 14, scale = 2)
    private BigDecimal monto;

    @Column(name = "fecha", nullable = false)
    private LocalDate fecha;

    @Column(name = "concepto", nullable = false, length = 200)
    private String concepto;

    @Column(name = "origen_tipo", nullable = false, length = 20)
    private String origenTipo;

    @Column(name = "origen_id", nullable = false)
    private Integer origenId;

    @Column(name = "anulado", nullable = false)
    private Boolean anulado = Boolean.FALSE;

    @Column(name = "anulado_en")
    private LocalDateTime anuladoEn;

    @Column(name = "usuario_id")
    private Integer usuarioId;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
