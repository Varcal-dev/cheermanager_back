package com.varcal.cheermanager.Models.Inventario;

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
@Table(name = "movimientos_inventario")
public class MovimientoInventario {
    /** Club (tenant): Hibernate lo asigna solo al guardar y filtra por el toda consulta HQL/JPA. */
    @org.hibernate.annotations.TenantId
    @jakarta.persistence.Column(name = "club_id", nullable = false, updatable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer clubId;


    public enum TipoMovimiento {
        entrada, salida, ajuste
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    // Antes apuntaba a Producto (el artículo genérico) — se corrige a
    // ProductoVariante porque el stock real se controla por talla/color, no
    // por artículo. "Entró 1 camiseta" no dice nada sin saber de qué talla.
    @ManyToOne
    @JoinColumn(name = "producto_variante_id", nullable = false)
    private ProductoVariante productoVariante;

    @Column(name = "tipo", nullable = false, columnDefinition = "varchar(50)")
    @Enumerated(EnumType.STRING)
    private TipoMovimiento tipo;

    @Column(name = "cantidad", nullable = false)
    private Integer cantidad;

    @Column(name = "motivo", length = 300)
    private String motivo; // ej. "Compra a proveedor Medellín", "Venta #123", "Ajuste por conteo físico"

    @Column(name = "fecha", nullable = false)
    private LocalDateTime fecha = LocalDateTime.now();

    @ManyToOne
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    // F2 2.5: costo de la compra (entradas) o promedio al que salio (salidas); proveedor (tercero) y referencia libres.
    @Column(name = "costo_unitario", precision = 15, scale = 4)
    private java.math.BigDecimal costoUnitario;

    @Column(name = "proveedor_id")
    private Integer proveedorId;

    @Column(name = "referencia", length = 60)
    private String referencia;
}