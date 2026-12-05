package com.varcal.cheermanager.Models.Costos;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Centro de costo (F2 2.1): donde se reparte un gasto. Puede apuntar a un grupo o evento existente. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "centros_costo")
public class CentroCosto {
    public static final String GRUPO = "GRUPO";
    public static final String EVENTO = "EVENTO";
    public static final String ADMINISTRACION = "ADMINISTRACION";
    public static final String INSTALACION = "INSTALACION";
    public static final String OTRO = "OTRO";
    public static final java.util.Set<String> TIPOS = java.util.Set.of(GRUPO, EVENTO, ADMINISTRACION, INSTALACION, OTRO);

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "nombre", nullable = false, length = 80)
    private String nombre;

    @Column(name = "tipo", nullable = false, length = 15)
    private String tipo;

    @Column(name = "grupo_id")
    private Integer grupoId;

    @Column(name = "evento_id")
    private Integer eventoId;

    @Column(name = "activo", nullable = false)
    private Boolean activo = Boolean.TRUE;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
