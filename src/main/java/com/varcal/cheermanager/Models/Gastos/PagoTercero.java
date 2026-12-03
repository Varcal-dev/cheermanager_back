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

/** Dinero que sale de una cuenta hacia un tercero. Lo que no se aplica a obligaciones es saldo a favor (anticipo). */
@Data
@NoArgsConstructor
@Entity
@Table(name = "pagos_tercero")
public class PagoTercero {
    public static final String PAGO = "PAGO";
    public static final String ANTICIPO = "ANTICIPO";

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "tercero_id", nullable = false)
    private Integer terceroId;

    @Column(name = "cuenta_id", nullable = false)
    private Integer cuentaId;

    @Column(name = "tipo", nullable = false, length = 10)
    private String tipo;

    @Column(name = "fecha", nullable = false)
    private LocalDate fecha;

    @Column(name = "monto", nullable = false, precision = 15, scale = 2)
    private BigDecimal monto;

    @Column(name = "referencia", length = 100)
    private String referencia;

    @Column(name = "movimiento_id")
    private Integer movimientoId;

    @Column(name = "anulado", nullable = false)
    private Boolean anulado = Boolean.FALSE;

    @Column(name = "motivo_anulacion", length = 300)
    private String motivoAnulacion;

    @Column(name = "anulado_por")
    private Integer anuladoPor;

    @Column(name = "anulado_en")
    private LocalDateTime anuladoEn;

    @Column(name = "creado_por")
    private Integer creadoPor;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
