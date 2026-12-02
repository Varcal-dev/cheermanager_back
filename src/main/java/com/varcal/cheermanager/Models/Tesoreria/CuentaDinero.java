package com.varcal.cheermanager.Models.Tesoreria;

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

/** Cuenta donde esta el dinero del club (caja en efectivo, banco, ...). Saldo = saldo inicial + movimientos vigentes. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "cuentas_dinero")
public class CuentaDinero {
    public static final String EFECTIVO = "EFECTIVO";
    public static final String BANCO = "BANCO";
    public static final String OTRO = "OTRO";

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "nombre", nullable = false, length = 80)
    private String nombre;

    @Column(name = "tipo", nullable = false, length = 20)
    private String tipo;

    @Column(name = "saldo_inicial", nullable = false, precision = 14, scale = 2)
    private BigDecimal saldoInicial = BigDecimal.ZERO;

    @Column(name = "activa", nullable = false)
    private Boolean activa = Boolean.TRUE;

    /** Desde cuando la cuenta lleva saldo: no se aceptan movimientos manuales anteriores. Null = sin limite. */
    @Column(name = "fecha_corte")
    private java.time.LocalDate fechaCorte;

    @Column(name = "creada_en")
    private LocalDateTime creadaEn;
}
