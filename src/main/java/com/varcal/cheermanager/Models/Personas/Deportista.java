package com.varcal.cheermanager.Models.Personas;

import java.time.LocalDate;
import java.util.List;

import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@Entity
@Table(name = "deportistas")
public class Deportista {
    /** Club (tenant): Hibernate lo asigna solo al guardar y filtra por el toda consulta HQL/JPA. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne(optional = false)
    @JoinColumn(name = "persona_id", nullable = false, unique = true)
    private Persona persona;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "estado_id")
    private EstadoPersona estado;

    @Column(name = "altura")
    private Integer altura;

    @Column(name = "peso")
    private Integer peso;

    @Column(name = "nivel_actual_id")
    private Integer nivelActualId;

    @Column(name = "fecha_inscripcion")
    private LocalDate fechaRegistro;

    @Column(name = "contacto_emergencia")
    private String contactoEmergencia;

    @Column(name = "convenio_id")
    private Integer convenioId;

    @Column(name = "foto_perfil")
    private String fotoPerfil;

    @OneToMany(mappedBy = "deportista", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<DeportistaPerteneceGrupo> historialGrupos;

    /**
     * Control de concurrencia optimista: Hibernate lo incrementa en cada UPDATE y lo compara en el WHERE. El formulario
     * de edicion lo devuelve junto con los datos para detectar que otro usuario guardo primero (409).
     * Nota: no confundir con campos {@code version} de negocio (p. ej. PeriodoContable).
     */
    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

}