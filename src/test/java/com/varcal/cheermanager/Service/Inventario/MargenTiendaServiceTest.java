package com.varcal.cheermanager.Service.Inventario;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Inventario.Producto;
import com.varcal.cheermanager.Models.Inventario.ProductoVariante;
import com.varcal.cheermanager.repository.Inventario.DetalleVentaRepository;
import com.varcal.cheermanager.repository.Inventario.ProductoVarianteRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

class MargenTiendaServiceTest {
    private static final LocalDate D = LocalDate.of(2026, 11, 1), H = LocalDate.of(2026, 11, 30);
    List<Object[]> filas;
    List<ProductoVariante> stock;
    LocalDate[] rango = new LocalDate[2];
    MargenTiendaService s;

    static BigDecimal d(String v) { return new BigDecimal(v); }

    static Object[] fila(int id, String nombre, long unidades, String ingreso, long conCosto, String ingresoConCosto, String costo) {
        return new Object[] { id, nombre, unidades, d(ingreso), conCosto, d(ingresoConCosto), d(costo) };
    }

    static ProductoVariante variante(boolean controla, Integer stock, String costo) {
        var p = new Producto();
        p.setRequiereControlStock(controla);
        var v = new ProductoVariante();
        v.setProducto(p);
        v.setStockActual(stock);
        v.setCostoPromedio(costo == null ? null : d(costo));
        return v;
    }

    @BeforeEach
    void init() {
        filas = new ArrayList<>();
        stock = new ArrayList<>();
        var det = Fakes.proxy(DetalleVentaRepository.class, new Repo().on("margenPorProducto", a -> { rango[0] = (LocalDate) a[0]; rango[1] = (LocalDate) a[1]; return filas; }));
        var var = Fakes.proxy(ProductoVarianteRepository.class, new Repo().on("findByStockActualGreaterThan", a -> stock));
        s = new MargenTiendaService(det, var);
    }

    @Test
    void margenPorProductoYTotales() {
        filas.add(fila(1, "Licra", 10, "500000", 10, "500000", "300000"));
        filas.add(fila(2, "Moño", 4, "40000", 4, "40000", "10000"));
        var i = s.informe(D, H);
        assertEquals(D, rango[0]);
        assertEquals(H, rango[1]);
        var licra = i.productos().get(0);
        assertEquals(d("200000.00"), licra.margen());
        assertEquals(d("40.00"), licra.margenPct());
        assertEquals(0, licra.unidadesSinCosto());
        assertEquals(d("540000.00"), i.totalIngreso());
        assertEquals(d("310000.00"), i.totalCosto());
        assertEquals(d("230000.00"), i.margenTotal());
        assertEquals(d("42.59"), i.margenTotalPct());
        assertEquals(0, i.totalIngresoSinCosto().signum());
    }

    @Test
    void ventasSinCostoNoEntranAlMargen() {
        // 10 vendidas por 500.000: 6 con costo (300.000 de ingreso, 180.000 de costo) y 4 sin costo
        filas.add(fila(1, "Licra", 10, "500000", 6, "300000", "180000"));
        var i = s.informe(D, H);
        var l = i.productos().get(0);
        assertEquals(4, l.unidadesSinCosto());
        assertEquals(d("200000.00"), l.ingresoSinCosto());
        assertEquals(d("120000.00"), l.margen());
        assertEquals(d("40.00"), l.margenPct());
        assertEquals(d("500000.00"), i.totalIngreso());
        assertEquals(d("200000.00"), i.totalIngresoSinCosto());
        assertEquals(4, i.unidadesSinCosto());
        // ingreso con costo + sin costo = ingreso total, siempre
        assertEquals(i.totalIngreso(), i.totalIngresoConCosto().add(i.totalIngresoSinCosto()));
    }

    @Test
    void productoTodoSinCostoNoTieneMargenNiPorcentaje() {
        filas.add(fila(1, "Licra", 3, "150000", 0, "0", "0"));
        var l = s.informe(D, H).productos().get(0);
        assertEquals(0, l.margen().signum());
        assertNull(l.margenPct());
        assertEquals(3, l.unidadesSinCosto());
    }

    @Test
    void sinVentasInformeVacio() {
        var i = s.informe(D, H);
        assertTrue(i.productos().isEmpty());
        assertNull(i.margenTotalPct());
        assertEquals(0, i.totalIngreso().signum());
    }

    @Test
    void valorDelInventario() {
        stock.add(variante(true, 10, "10000"));      // 100.000
        stock.add(variante(true, 5, "2000.5"));      // 10.002,50
        stock.add(variante(true, 7, null));          // sin costo
        stock.add(variante(false, 99, "5"));         // digital: no cuenta
        var inv = s.informe(D, H).inventario();
        assertEquals(22, inv.unidades());
        assertEquals(d("110002.50"), inv.valor());
        assertEquals(7, inv.unidadesSinCosto());
        assertEquals(1, inv.variantesSinCosto());
    }

    @Test
    void validaElRango() {
        assertThrows(IllegalArgumentException.class, () -> s.informe(null, H));
        assertThrows(IllegalArgumentException.class, () -> s.informe(H, D));
        assertThrows(IllegalArgumentException.class, () -> s.informe(LocalDate.of(2010, 1, 1), H));
    }
}
