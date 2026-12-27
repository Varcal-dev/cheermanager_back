package com.varcal.cheermanager.Models.Evaluaciones;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@Entity
@Table(name = "tryout_puntajes")
public class TryoutPuntaje {
    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "candidato_id", nullable = false)
    private Integer candidatoId;

    @Column(name = "criterio_id", nullable = false)
    private Integer criterioId;

    @Column(name = "puntaje", nullable = false)
    private Integer puntaje;
}
