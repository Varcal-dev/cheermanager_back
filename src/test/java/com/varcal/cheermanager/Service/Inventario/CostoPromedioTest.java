package com.varcal.cheermanager.Service.Inventario;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class CostoPromedioTest {
    private static BigDecimal d(String v) { return new BigDecimal(v); }

    @Test
    void primerCostoSeQuedaTalCual() {
        assertEquals(d("12000.0000"), CostoPromedio.tras(0, null, 10, d("12000")));
    }

    @Test
    void sinCostoPrevioElStockAnteriorNoSePondera() {
        // 5 unidades sin costo + 5 a 10.000: el promedio es el del unico costo conocido, no 5.000
        assertEquals(d("10000.0000"), CostoPromedio.tras(5, null, 5, d("10000")));
    }

    @Test
    void promedioPonderado() {
        // 10 a 10.000 + 30 a 20.000 = 700.000 / 40 = 17.500
        assertEquals(d("17500.0000"), CostoPromedio.tras(10, d("10000"), 30, d("20000")));
    }

    @Test
    void redondeaACuatroDecimales() {
        // (1*10 + 2*10.0001... ) simple: 1 a 1 y 2 a 2 -> 5/3 = 1.6667
        assertEquals(d("1.6667"), CostoPromedio.tras(1, d("1"), 2, d("2")));
    }

    @Test
    void entradaSinCostoNoCambiaElPromedio() {
        assertEquals(d("10000"), CostoPromedio.tras(10, d("10000"), 5, null));
        assertNull(CostoPromedio.tras(10, null, 5, null));
    }

    @Test
    void stockCeroEmpiezaDeNuevo() {
        assertEquals(d("30000.0000"), CostoPromedio.tras(0, d("10000"), 4, d("30000")));
    }

    @Test
    void cantidadCeroNoCambia() {
        assertEquals(d("10000"), CostoPromedio.tras(10, d("10000"), 0, d("99999")));
    }
}
