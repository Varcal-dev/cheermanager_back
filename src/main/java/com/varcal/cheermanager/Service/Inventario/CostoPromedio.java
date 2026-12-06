package com.varcal.cheermanager.Service.Inventario;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Costo promedio ponderado de una variante (F2 2.5). Sin dependencias: se prueba solo. */
public final class CostoPromedio {
    private CostoPromedio() {
    }

    /**
     * Nuevo promedio tras una entrada con costo.
     *  - Sin costo anterior (stock nuevo o anterior a la funcion): el primer costo registrado pasa a ser el promedio;
     *    las unidades que ya habia sin costo se valoran con el.
     *  - Con costo anterior: (stock*promedio + cantidad*costo) / (stock+cantidad), a 4 decimales.
     * Sin costo en la entrada (o cantidad no positiva) el promedio no cambia.
     */
    public static BigDecimal tras(int stockAntes, BigDecimal promedioAntes, int cantidad, BigDecimal costoEntrada) {
        if (costoEntrada == null || cantidad <= 0) return promedioAntes;
        if (promedioAntes == null || stockAntes <= 0) return costoEntrada.setScale(4, RoundingMode.HALF_UP);
        BigDecimal valor = promedioAntes.multiply(BigDecimal.valueOf(stockAntes)).add(costoEntrada.multiply(BigDecimal.valueOf(cantidad)));
        return valor.divide(BigDecimal.valueOf((long) stockAntes + cantidad), 4, RoundingMode.HALF_UP);
    }
}
