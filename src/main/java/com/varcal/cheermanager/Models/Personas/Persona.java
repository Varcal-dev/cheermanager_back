package com.varcal.cheermanager.Models.Personas;

import java.time.LocalDate;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@Entity
@Table(name = "personas", uniqueConstraints = {@jakarta.persistence.UniqueConstraint(name = "uk_persona_club_numero_documento", columnNames = {"club_id", "numero_documento"})})
public class Persona {
    /** Club (tenant): Hibernate lo asigna solo al guardar y filtra por el toda consulta HQL/JPA. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "nombre", nullable = false)
    private String nombre;

    @Column(name = "apellidos", nullable = false)
    private String apellidos;

    @Column(name = "numero_documento")
    private String numeroDocumento;

    @Column(name = "tipo_documento")
    private String tipoDocumento;

    @Column(name = "direccion")
    private String direccion;

    @Column(name = "telefono")
    private String telefono;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    @Column(name = "genero_id")
    private Integer generoId;

    /**
     * Control de concurrencia optimista: Hibernate lo incrementa en cada UPDATE y lo compara en el WHERE. El formulario
     * de edicion lo devuelve junto con los datos para detectar que otro usuario guardo primero (409).
     * Nota: no confundir con campos {@code version} de negocio (p. ej. PeriodoContable).
     */
    @Version
    @Column(name = "version", nullable = false)
    private Integer version;
}