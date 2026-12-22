package com.varcal.cheermanager.Models.Funcionalidad;

import java.time.LocalDateTime;

import com.varcal.cheermanager.Models.Auth.Usuario;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@Entity
@Table(name = "auditoria")
public class Auditoria {
    /** Club (tenant): Hibernate lo asigna solo al guardar y filtra por el toda consulta HQL/JPA. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;


    public enum AccionEnum {
        INSERT, UPDATE, DELETE,
        /** Descarga de datos (exportes CSV). No cambia registros: el detalle dice que se exporto y con que filtros. */
        EXPORTE,
        /** Cambio de los permisos de un rol (la relacion rol-permisos no aparece en el snapshot de la entidad). */
        PERMISOS
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "usuario_id") // null = tarea programada (ip_usuario = SISTEMA)
    private Usuario usuario;

    @Column(name = "tabla_afectada", nullable = false, length = 50)
    private String tablaAfectada;

    @Column(name = "accion", nullable = false, columnDefinition = "varchar(50)")
    @Enumerated(EnumType.STRING)
    private AccionEnum accion;

    @Column(name = "registro_id")
    private Integer registroId;

    @Column(name = "valores_anteriores", columnDefinition = "TEXT")
    private String valoresAnteriores;

    @Column(name = "nuevos_valores", columnDefinition = "TEXT")
    private String nuevosValores;

    @Column(name = "fecha", nullable = false)
    private LocalDateTime fecha = LocalDateTime.now();

    @Column(name = "ip_usuario", length = 45)
    private String ipUsuario;

    /** Correo del superadmin de la plataforma si el cambio se hizo desde una sesion de soporte; null si fue el propio usuario. */
    @Column(name = "soporte_por", length = 255)
    private String soportePor;
}