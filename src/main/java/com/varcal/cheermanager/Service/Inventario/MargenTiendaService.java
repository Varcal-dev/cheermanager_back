package com.varcal.cheermanager.Service.Inventario;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Inventario.ProductoVariante;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.repository.Inventario.DetalleVentaRepository;
import com.varcal.cheermanager.repository.Inventario.ProductoVarianteRepository;

/**
 * Margen de la tienda (F2 2.5): por producto, lo vendido contra el costo que quedo congelado en cada venta.
 *  - Solo las lineas con costo entran al margen; las que se vendieron antes de registrar costos salen aparte, «sin costo»,
 *    sin inventar cifras. Margen = ingreso con costo - costo.
 *  - Valor del inventario: unidades en bodega x costo promedio; las unidades sin costo se cuentan aparte.
 * Informe de gestion, no contable.
 */
@Service
public class MargenTiendaService {
    public static final String AVISO = "Informe de gestión, no contable. Las ventas anteriores al registro de costos salen «sin costo» y no entran al margen.";
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final long MAX_DIAS = 366L * 5;

    public record LineaProducto(Integer productoId, String nombre, long unidades, BigDecimal ingreso, long unidadesSinCosto,
                                BigDecimal ingresoSinCosto, BigDecimal ingresoConCosto, BigDecimal costo, BigDecimal margen,
                                BigDecimal margenPct) {
    }

    public record Inventario(long unidades, BigDecimal valor, long unidadesSinCosto, int variantesSinCosto) {
    }

    public record Informe(LocalDate desde, LocalDate hasta, String aviso, List<LineaProducto> productos, BigDecimal totalIngreso,
                          BigDecimal totalIngresoConCosto, BigDecimal totalIngresoSinCosto, BigDecimal totalCosto,
                          BigDecimal margenTotal, BigDecimal margenTotalPct, long unidadesSinCosto, Inventario inventario) {
    }

    private final DetalleVentaRepository detalles;
    private final ProductoVarianteRepository variantes;

    public MargenTiendaService(DetalleVentaRepository detalles, ProductoVarianteRepository variantes) {
        this.detalles = detalles;
        this.variantes = variantes;
    }

    @Transactional(readOnly = true)
    public Informe informe(LocalDate desde, LocalDate hasta) {
        if (desde == null) throw new IllegalArgumentException("Indica la fecha desde");
        if (hasta == null) hasta = SuscripcionService.hoy();
        if (hasta.isBefore(desde)) throw new IllegalArgumentException("La fecha hasta no puede ser anterior a la fecha desde");
        if (java.time.temporal.ChronoUnit.DAYS.between(desde, hasta) > MAX_DIAS) throw new IllegalArgumentException("El rango no puede pasar de 5 años");

        List<LineaProducto> lineas = new ArrayList<>();
        BigDecimal tIngreso = BigDecimal.ZERO, tConCosto = BigDecimal.ZERO, tCosto = BigDecimal.ZERO;
        long sinCostoTotal = 0;
        for (Object[] f : detalles.margenPorProducto(desde, hasta)) {
            long unidades = num(f[2]).longValue();
            BigDecimal ingreso = dos(num(f[3]));
            long unidadesConCosto = num(f[4]).longValue();
            BigDecimal ingresoConCosto = dos(num(f[5]));
            BigDecimal costo = dos(num(f[6]));
            BigDecimal margen = ingresoConCosto.subtract(costo);
            long sinCosto = unidades - unidadesConCosto;
            lineas.add(new LineaProducto((Integer) f[0], (String) f[1], unidades, ingreso, sinCosto, ingreso.subtract(ingresoConCosto),
                    ingresoConCosto, costo, margen, pct(margen, ingresoConCosto)));
            tIngreso = tIngreso.add(ingreso);
            tConCosto = tConCosto.add(ingresoConCosto);
            tCosto = tCosto.add(costo);
            sinCostoTotal += sinCosto;
        }
        BigDecimal margenTotal = tConCosto.subtract(tCosto);
        return new Informe(desde, hasta, AVISO, lineas, tIngreso, tConCosto, tIngreso.subtract(tConCosto), tCosto, margenTotal,
                pct(margenTotal, tConCosto), sinCostoTotal, inventario());
    }

    private Inventario inventario() {
        long unidades = 0, sinCosto = 0;
        int variantesSinCosto = 0;
        BigDecimal valor = BigDecimal.ZERO;
        for (ProductoVariante v : variantes.findByStockActualGreaterThan(0)) {
            if (v.getProducto() != null && !Boolean.TRUE.equals(v.getProducto().getRequiereControlStock())) continue;
            int stock = v.getStockActual();
            unidades += stock;
            if (v.getCostoPromedio() == null) {
                sinCosto += stock;
                variantesSinCosto++;
            } else {
                valor = valor.add(v.getCostoPromedio().multiply(BigDecimal.valueOf(stock)));
            }
        }
        return new Inventario(unidades, dos(valor), sinCosto, variantesSinCosto);
    }

    private static BigDecimal num(Object o) {
        if (o == null) return BigDecimal.ZERO;
        return o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    }

    private static BigDecimal dos(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** Margen / ingreso con costo, en %; null si no hay ingreso con costo. */
    private static BigDecimal pct(BigDecimal margen, BigDecimal base) {
        if (base.signum() == 0) return null;
        return margen.multiply(CIEN).divide(base, 2, RoundingMode.HALF_UP);
    }
}
