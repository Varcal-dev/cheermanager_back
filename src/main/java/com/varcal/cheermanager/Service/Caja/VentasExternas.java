package com.varcal.cheermanager.Service.Caja;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reglas comunes de las ventas a compradores externos (sin persona del club). No generan factura ni pago: lo
 * cobrado es el total de la propia venta, de contado y en su fecha, y deja de contar si la venta se anula.
 * Una venta es "externa" para el dinero cuando no tiene persona NI factura (si tuviera factura, el cobro ya se
 * cuenta por sus pagos).
 */
public final class VentasExternas {

    /** Linea con la que aparecen en el resumen "por tipo" de la caja. */
    public static final String TIPO_EN_CAJA = "Ventas a externos";
    public static final String SIN_METODO = "Sin método";

    private VentasExternas() {
    }

    /**
     * Metodo del catalogo que corresponde al texto: nombre exacto o, si no, el primero que empiece asi
     * ("Transferencia" -> "Transferencia bancaria"). Vacio si no hay texto o no se reconoce.
     */
    public static Optional<String> delCatalogo(String texto, Collection<String> catalogo) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        String buscado = texto.trim().toLowerCase(Locale.ROOT);
        return catalogo.stream().filter(m -> m.toLowerCase(Locale.ROOT).equals(buscado)).findFirst()
                .or(() -> catalogo.stream().filter(m -> m.toLowerCase(Locale.ROOT).startsWith(buscado)).findFirst());
    }

    /** Nombre con el que se suma una venta ya guardada. Las antiguas pueden traer texto libre o nada. */
    public static String metodo(String texto, Collection<String> catalogo) {
        if (texto == null || texto.isBlank()) {
            return SIN_METODO;
        }
        return delCatalogo(texto, catalogo).orElse(texto.trim());
    }

    /**
     * Suma lineas (metodo guardado, cantidad, total) agrupando por el metodo del catalogo. Cada fila de entrada es
     * [texto, cantidad, total].
     */
    public static List<CajaService.Linea> porMetodo(List<Object[]> filas, Collection<String> catalogo) {
        Map<String, CajaService.Linea> m = new LinkedHashMap<>();
        for (Object[] f : filas) {
            String nombre = metodo((String) f[0], catalogo);
            CajaService.Linea nueva = new CajaService.Linea(nombre, ((Number) f[1]).longValue(), dec(f[2]));
            m.merge(nombre, nueva, VentasExternas::sumar);
        }
        return List.copyOf(m.values());
    }

    static CajaService.Linea sumar(CajaService.Linea a, CajaService.Linea b) {
        return new CajaService.Linea(a.nombre(), a.cantidad() + b.cantidad(), a.total().add(b.total()));
    }

    private static BigDecimal dec(Object o) {
        return o instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(o));
    }
}
