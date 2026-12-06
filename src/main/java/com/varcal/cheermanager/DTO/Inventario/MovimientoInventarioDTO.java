package com.varcal.cheermanager.DTO.Inventario;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import lombok.Data;

@Data
public class MovimientoInventarioDTO {
    @NotNull(message = "Indica la variante del producto")
    private Integer productoVarianteId;
    @NotBlank(message = "Indica el tipo de movimiento (entrada, salida o ajuste)")
    private String tipo; // entrada, salida, ajuste
    @NotNull(message = "Indica la cantidad")
    @Positive(message = "La cantidad del movimiento debe ser mayor a cero")
    private Integer cantidad;
    @Size(max = 300, message = "El motivo admite maximo 300 caracteres")
    private String motivo;
    /** Solo en entradas (compras): costo por unidad. Recalcula el costo promedio de la variante. No crea gasto. */
    @jakarta.validation.constraints.DecimalMin(value = "0.00", message = "El costo unitario no puede ser negativo")
    @jakarta.validation.constraints.Digits(integer = 11, fraction = 4, message = "El costo unitario admite hasta 11 enteros y 4 decimales")
    private java.math.BigDecimal costoUnitario;
    /** Solo en entradas: proveedor (tercero), opcional. */
    private Integer proveedorId;
    /** Solo en entradas: numero de factura de compra u otra referencia, opcional. */
    @Size(max = 60, message = "La referencia admite maximo 60 caracteres")
    private String referencia;
}