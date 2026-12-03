package com.varcal.cheermanager.Models.Gastos;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Categoria de gasto con un nivel de subcategorias (padreId). El codigo contable lo llena el contador. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "categorias_gasto")
public class CategoriaGasto {
    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "nombre", nullable = false, length = 80)
    private String nombre;

    @Column(name = "padre_id")
    private Integer padreId;

    @Column(name = "codigo_contable", length = 20)
    private String codigoContable;

    @Column(name = "activa", nullable = false)
    private Boolean activa = Boolean.TRUE;
}
