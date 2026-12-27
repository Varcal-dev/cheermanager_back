package com.varcal.cheermanager.Models.Evaluaciones;

import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Un interesado evaluado con una plantilla de tryout en una fecha; termina APROBADO o RECHAZADO. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "tryout_candidatos")
public class TryoutCandidato {
    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "plantilla_id", nullable = false)
    private Integer plantillaId;

    @Column(name = "interesado_id", nullable = false)
    private Integer interesadoId;

    @Column(name = "fecha", nullable = false)
    private LocalDate fecha;

    @Column(name = "decision", nullable = false, length = 12)
    private String decision = "PENDIENTE";

    @Column(name = "nota", length = 300)
    private String nota;

    @Column(name = "decidido_en")
    private LocalDateTime decididoEn;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private LocalDateTime creadoEn = LocalDateTime.now();
}
