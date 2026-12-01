package com.varcal.cheermanager.DTO.Inventario;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

import lombok.Data;

@Data
public class VentaDTO {
    // Exactamente uno de los dos: personaId (comprador del club) o
    // compradorExterno (comprador que no es del club, identificado por su
    // documento). El service rechaza si vienen ambos o ninguno.
    private Integer personaId;
    @Valid
    private CompradorExterno compradorExterno;

    @Size(max = 30, message = "El metodo de pago admite maximo 30 caracteres")
    private String metodoPago;
    // Ya no se admite: VentaService rechaza la venta si viene (cargarla a una factura existente no la cobraba).
    // Se conserva el campo para poder responder con un mensaje claro.
    private Integer facturaId;

    // Compradores del club: null o true = pagada al momento (se crea el pago "Pagado" sobre la factura de tienda);
    // false = se deja a cuenta (factura pendiente, vence a 10 dias). Compradores externos: se cobran al momento
    // (false se rechaza).
    private Boolean pagada;

    @NotEmpty(message = "La venta debe tener al menos un item")
    @Valid
    private List<ItemVentaDTO> items;

    /**
     * Datos para facturar a quien no es del club. Si ya existe una persona con ese documento se usa esa ficha tal
     * como esta (los nombres enviados no la cambian).
     */
    @Data
    public static class CompradorExterno {
        @NotBlank(message = "Indica los nombres del comprador")
        @Size(max = 100, message = "Los nombres del comprador admiten maximo 100 caracteres")
        private String nombres;
        @NotBlank(message = "Indica los apellidos del comprador")
        @Size(max = 100, message = "Los apellidos del comprador admiten maximo 100 caracteres")
        private String apellidos;
        @NotBlank(message = "Indica el tipo de documento del comprador")
        @Size(max = 20, message = "El tipo de documento admite maximo 20 caracteres")
        private String tipoDocumento;
        @NotBlank(message = "Indica el numero de documento del comprador")
        @Size(max = 30, message = "El numero de documento admite maximo 30 caracteres")
        private String numeroDocumento;
        @Size(max = 150, message = "El contacto del comprador admite maximo 150 caracteres")
        private String contacto;
    }

    @Data
    public static class ItemVentaDTO {
        @NotNull(message = "Indica la variante del producto")
        private Integer productoVarianteId;
        @NotNull(message = "Indica la cantidad")
        @Positive(message = "La cantidad debe ser mayor a cero")
        private Integer cantidad;
    }
}