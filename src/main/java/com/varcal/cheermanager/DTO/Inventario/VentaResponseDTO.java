package com.varcal.cheermanager.DTO.Inventario;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import lombok.Data;

@Data
public class VentaResponseDTO {
    private Integer id;
    private LocalDate fecha;
    private BigDecimal total;
    private String metodoPago;
    private Integer personaId;
    private String nombreComprador; // nombre de la Persona, o el externo si aplica
    private Boolean compradorExterno; // la venta se hizo a alguien que no era del club
    private String documentoComprador; // solo externos con ficha, ej. "CC 1117500"
    private Integer facturaId;
    private String numeroFactura; // ej. "FAC-VTA-2026-0001" — null solo en ventas antiguas a externos
    private List<DetalleVentaResponseDTO> detalles;
    private Boolean anulada;
    private String motivoAnulacion;
    private java.time.LocalDateTime fechaAnulacion;

    @Data
    public static class DetalleVentaResponseDTO {
        private Integer productoVarianteId;
        private String skuVariante;
        private String nombreProducto;
        private String talla;
        private String color;
        private Integer cantidad;
        private BigDecimal precioUnitario;
        private BigDecimal subtotal;
    }
}