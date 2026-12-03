package com.varcal.cheermanager.Models.Gastos;

import java.time.LocalDateTime;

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

/**
 * Archivo (PDF o imagen) que respalda un tercero o un movimiento de dinero. La
 * ruta es interna y nunca se expone: se
 * descarga solo por el endpoint autenticado del club. No se borra: se retira
 * con motivo.
 */
@Data
@NoArgsConstructor
@Entity
@Table(name = "soportes")
public class Soporte {
    public static final String TERCERO = "TERCERO";
    public static final String MOVIMIENTO = "MOVIMIENTO";
    public static final String OBLIGACION = "OBLIGACION";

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

    @Column(name = "nombre_original", nullable = false, length = 200)
    private String nombreOriginal;

    @Column(name = "tipo_mime", nullable = false, length = 50)
    private String tipoMime;

    @Column(name = "tamano", nullable = false)
    private Integer tamano;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", columnDefinition = "CHAR(64)")
    private String sha256;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "ruta", nullable = false, length = 300)
    private String ruta;

    @Column(name = "subido_por")
    private Integer subidoPor;

    @Column(name = "subido_en")
    private LocalDateTime subidoEn;

    @Column(name = "retirado", nullable = false)
    private Boolean retirado = Boolean.FALSE;

    @Column(name = "motivo_retiro", length = 300)
    private String motivoRetiro;

    @Column(name = "retirado_por")
    private Integer retiradoPor;

    @Column(name = "retirado_en")
    private LocalDateTime retiradoEn;
}
