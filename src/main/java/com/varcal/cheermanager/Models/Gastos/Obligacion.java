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

/** Un gasto del club con un tercero. El saldo y el estado se calculan con las aplicaciones de pago; el total es fijo. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "obligaciones")
public class Obligacion {
    public static final String FACTURA_ELECTRONICA = "FACTURA_ELECTRONICA";
    public static final String DOCUMENTO_SOPORTE = "DOCUMENTO_SOPORTE";
    public static final String CUENTA_COBRO = "CUENTA_COBRO";
    public static final String RECIBO = "RECIBO";
    public static final String SIN_SOPORTE = "SIN_SOPORTE";
    public static final String APROBADA = "APROBADA";
    public static final String PENDIENTE = "PENDIENTE";
    public static final String RECHAZADA = "RECHAZADA";
    public static final java.util.List<String> TIPOS_SOPORTE =
            java.util.List.of(FACTURA_ELECTRONICA, DOCUMENTO_SOPORTE, CUENTA_COBRO, RECIBO, SIN_SOPORTE);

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

    @Column(name = "fecha_emision", nullable = false)
    private LocalDate fechaEmision;

    @Column(name = "fecha_vencimiento", nullable = false)
    private LocalDate fechaVencimiento;

    @Column(name = "subtotal", nullable = false, precision = 15, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "iva", nullable = false, precision = 15, scale = 2)
    private BigDecimal iva = BigDecimal.ZERO;

    @Column(name = "retenciones", nullable = false, precision = 15, scale = 2)
    private BigDecimal retenciones = BigDecimal.ZERO;

    @Column(name = "total", nullable = false, precision = 15, scale = 2)
    private BigDecimal total;

    @Column(name = "tipo_soporte", nullable = false, length = 25)
    private String tipoSoporte;

    @Column(name = "numero_soporte", length = 60)
    private String numeroSoporte;

    @Column(name = "cufe", length = 100)
    private String cufe;

    @Column(name = "anulada", nullable = false)
    private Boolean anulada = Boolean.FALSE;

    @Column(name = "motivo_anulacion", length = 300)
    private String motivoAnulacion;

    @Column(name = "anulada_por")
    private Integer anuladaPor;

    @Column(name = "anulada_en")
    private LocalDateTime anuladaEn;

    /** Si nacio de una plantilla recurrente: cual y de que periodo (YYYY-MM). Unico por plantilla y periodo. */
    @Column(name = "recurrente_id")
    private Integer recurrenteId;

    @Column(name = "periodo", length = 7)
    private String periodo;

    /** APROBADA (por defecto), PENDIENTE (no se puede pagar) o RECHAZADA. */
    @Column(name = "estado_aprobacion", nullable = false, length = 10)
    private String estadoAprobacion = APROBADA;

    @Column(name = "aprobado_por")
    private Integer aprobadoPor;

    @Column(name = "aprobado_en")
    private LocalDateTime aprobadoEn;

    @Column(name = "creado_por")
    private Integer creadoPor;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
