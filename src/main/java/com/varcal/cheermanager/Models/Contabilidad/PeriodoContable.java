package com.varcal.cheermanager.Models.Contabilidad;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Un mes del club frente al contador (F1 1.7). ENTREGADO bloquea los registros del modulo financiero con fecha en ese mes. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "periodos_contables")
public class PeriodoContable {
    public static final String ABIERTO = "ABIERTO";
    public static final String ENTREGADO = "ENTREGADO";

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    /** "YYYY-MM". */
    @Column(name = "periodo", nullable = false, length = 7)
    private String periodo;

    @Column(name = "estado", nullable = false, length = 12)
    private String estado = ABIERTO;

    /** Cuantas veces se ha entregado; la siguiente entrega tras una reapertura es la version + 1. */
    @Column(name = "version", nullable = false)
    private Integer version = 0;

    @Column(name = "entregado_por")
    private Integer entregadoPor;

    @Column(name = "entregado_en")
    private LocalDateTime entregadoEn;

    @Column(name = "reabierto_por")
    private Integer reabiertoPor;

    @Column(name = "reabierto_en")
    private LocalDateTime reabiertoEn;
}
