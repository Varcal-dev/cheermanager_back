package com.varcal.cheermanager.Models.Org_dep;

import java.time.LocalDate;

import com.varcal.cheermanager.Models.Personas.Deportista;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Data;

@Data
@Entity
@Table(name = "grupo_deportista")
public class DeportistaPerteneceGrupo {
    /** Club (tenant): Hibernate lo asigna solo al guardar y filtra por el toda consulta HQL/JPA. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;


    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "grupo_entrenamiento_id")
    private GrupoEntrenamiento grupo;

    @ManyToOne
    @JoinColumn(name = "deportista_id")
    private Deportista deportista;

    /** Desde cuando esta en el grupo (F2 2.2): fija a que centro de costo van sus facturas de esa epoca. */
    @jakarta.persistence.Column(name = "fecha_inicio", nullable = false)
    private LocalDate fechaInicio;

    private LocalDate fechaFin;
}