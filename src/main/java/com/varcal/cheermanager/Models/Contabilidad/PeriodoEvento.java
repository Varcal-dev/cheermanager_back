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

/** Historial de entregas y reaperturas de un mes. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "periodo_eventos")
public class PeriodoEvento {
    public static final String ENTREGA = "ENTREGA";
    public static final String REAPERTURA = "REAPERTURA";

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "periodo", nullable = false, length = 7)
    private String periodo;

    @Column(name = "tipo", nullable = false, length = 12)
    private String tipo;

    @Column(name = "version", nullable = false)
    private Integer version;

    @Column(name = "motivo", length = 300)
    private String motivo;

    @Column(name = "usuario_id")
    private Integer usuarioId;

    @Column(name = "creado_en", nullable = false)
    private LocalDateTime creadoEn;
}
