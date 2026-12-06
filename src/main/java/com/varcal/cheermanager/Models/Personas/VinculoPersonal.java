package com.varcal.cheermanager.Models.Personas;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Vinculo de un entrenador con el club: modalidad, vigencia y valor pactado (F3 3.1). */
@Data
@NoArgsConstructor
@Entity
@Table(name = "vinculos_personal")
public class VinculoPersonal {
    public static final java.util.Set<String> MODALIDADES = java.util.Set.of("LABORAL", "PRESTACION_SERVICIOS");
    public static final java.util.Set<String> UNIDADES = java.util.Set.of("HORA", "SESION", "MES");

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "entrenador_id", nullable = false, updatable = false)
    private Integer entrenadorId;

    @Column(name = "tercero_id")
    private Integer terceroId;

    @Column(name = "modalidad", nullable = false, length = 20, updatable = false)
    private String modalidad;

    @Column(name = "vigente_desde", nullable = false, updatable = false)
    private LocalDate vigenteDesde;

    /** null = sin fecha de fin. */
    @Column(name = "vigente_hasta")
    private LocalDate vigenteHasta;

    @Column(name = "valor", nullable = false, precision = 15, scale = 2, updatable = false)
    private BigDecimal valor;

    @Column(name = "unidad", nullable = false, length = 10, updatable = false)
    private String unidad;

    @Column(name = "descripcion", length = 200)
    private String descripcion;

    @Column(name = "anulado", nullable = false)
    private Boolean anulado = Boolean.FALSE;
}
