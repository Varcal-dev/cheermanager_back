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

/** Proveedor, contratista, empleado u otro a quien el club le paga. Una sola clase por tercero. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "terceros")
public class Tercero {
    public static final java.util.Set<String> CLASES = java.util.Set.of("PROVEEDOR", "CONTRATISTA", "EMPLEADO", "OTRO");
    public static final java.util.Set<String> TIPOS_PERSONA = java.util.Set.of("NATURAL", "JURIDICA");
    public static final java.util.Set<String> TIPOS_DOCUMENTO = java.util.Set.of("CC", "CE", "NIT", "PASAPORTE", "TI", "OTRO");

    @org.hibernate.annotations.TenantId
    @Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "clase", nullable = false, length = 12)
    private String clase;

    @Column(name = "tipo_persona", nullable = false, length = 10)
    private String tipoPersona;

    @Column(name = "tipo_documento", nullable = false, length = 10)
    private String tipoDocumento;

    @Column(name = "numero_documento", nullable = false, length = 20)
    private String numeroDocumento;

    /** Digito de verificacion (solo NIT). */
    @Column(name = "dv", length = 1)
    private String dv;

    @Column(name = "nombre", nullable = false, length = 150)
    private String nombre;

    /** true si el tercero expide factura (si no, se le paga con documento soporte). */
    @Column(name = "factura", nullable = false)
    private Boolean factura = Boolean.FALSE;

    @Column(name = "email", length = 120)
    private String email;

    @Column(name = "telefono", length = 30)
    private String telefono;

    @Column(name = "notas", length = 300)
    private String notas;

    @Column(name = "persona_id")
    private Integer personaId;

    @Column(name = "activo", nullable = false)
    private Boolean activo = Boolean.TRUE;

    @Column(name = "creado_en")
    private LocalDateTime creadoEn;
}
