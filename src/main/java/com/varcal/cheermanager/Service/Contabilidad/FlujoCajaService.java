package com.varcal.cheermanager.Service.Contabilidad;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Tesoreria.CuentaDineroRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;

/**
 * Flujo de caja de un mes por cuenta (F1 1.7): saldo inicial, cobros, egresos, traslados y saldo final, mas los egresos
 * por categoria. Es un informe de gestion, no contable. Los traslados mueven dinero entre cuentas: no son ingreso ni gasto.
 */
@Service
public class FlujoCajaService {

    public static final String AVISO = "Informe de gestión, no contable: el contador lleva la contabilidad.";

    public record CuentaFlujo(Integer cuentaId, String nombre, String tipo, BigDecimal saldoInicial, BigDecimal cobros,
                              BigDecimal egresos, BigDecimal trasladosEntrada, BigDecimal trasladosSalida, BigDecimal saldoFinal) {
    }

    public record LineaCategoria(Integer categoriaId, String nombre, String codigoContable, BigDecimal total) {
    }

    public record LineaOrigen(String origen, BigDecimal total) {
    }

    public record Flujo(String periodo, String aviso, List<CuentaFlujo> cuentas, List<LineaOrigen> cobrosPorOrigen,
                        List<LineaCategoria> egresosPorCategoria, BigDecimal saldoInicial, BigDecimal totalCobros,
                        BigDecimal totalEgresos, BigDecimal flujoNeto, BigDecimal saldoFinal, BigDecimal descuadreTraslados) {
    }

    private final MovimientoDineroRepository movimientos;
    private final CuentaDineroRepository cuentas;
    private final CategoriaGastoRepository categorias;

    public FlujoCajaService(MovimientoDineroRepository movimientos, CuentaDineroRepository cuentas, CategoriaGastoRepository categorias) {
        this.movimientos = movimientos;
        this.cuentas = cuentas;
        this.categorias = categorias;
    }

    private static BigDecimal n(Object o) {
        return o == null ? BigDecimal.ZERO : (BigDecimal) o;
    }

    @Transactional(readOnly = true)
    public Flujo flujo(String periodo) {
        YearMonth ym = PeriodoContableService.parsear(periodo);
        var desde = ym.atDay(1);
        var hasta = ym.atEndOfMonth();

        Map<Integer, BigDecimal> previo = new HashMap<>();
        for (Object[] f : movimientos.netoAntesDe(desde)) previo.put((Integer) f[0], n(f[1]));
        Map<Integer, BigDecimal[]> mes = new HashMap<>(); // [cobros, egresos, trasladoEntra, trasladoSale]
        for (Object[] f : movimientos.totalesPorCuentaClase(desde, hasta)) {
            BigDecimal[] a = mes.computeIfAbsent((Integer) f[0], k -> new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO });
            boolean ingreso = MovimientoDinero.INGRESO.equals(f[1]);
            boolean traslado = MovimientoDinero.CLASE_TRASLADO.equals(f[2]);
            int i = traslado ? (ingreso ? 2 : 3) : (ingreso ? 0 : 1);
            a[i] = a[i].add(n(f[3]));
        }

        List<CuentaFlujo> lista = new ArrayList<>();
        BigDecimal sIni = BigDecimal.ZERO, sCob = BigDecimal.ZERO, sEgr = BigDecimal.ZERO, sTe = BigDecimal.ZERO, sTs = BigDecimal.ZERO, sFin = BigDecimal.ZERO;
        for (CuentaDinero c : cuentas.findAll()) {
            if (c.getFechaCorte() != null && c.getFechaCorte().isAfter(hasta)) continue; // la cuenta aun no llevaba saldo
            BigDecimal[] a = mes.getOrDefault(c.getId(), new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO });
            BigDecimal inicial = (c.getSaldoInicial() == null ? BigDecimal.ZERO : c.getSaldoInicial()).add(previo.getOrDefault(c.getId(), BigDecimal.ZERO));
            BigDecimal fin = inicial.add(a[0]).add(a[2]).subtract(a[1]).subtract(a[3]);
            boolean vacia = inicial.signum() == 0 && fin.signum() == 0 && a[0].signum() == 0 && a[1].signum() == 0 && a[2].signum() == 0 && a[3].signum() == 0;
            if (vacia && !Boolean.TRUE.equals(c.getActiva())) continue;
            lista.add(new CuentaFlujo(c.getId(), c.getNombre(), c.getTipo(), inicial, a[0], a[1], a[2], a[3], fin));
            sIni = sIni.add(inicial); sCob = sCob.add(a[0]); sEgr = sEgr.add(a[1]); sTe = sTe.add(a[2]); sTs = sTs.add(a[3]); sFin = sFin.add(fin);
        }
        lista.sort(Comparator.comparing(CuentaFlujo::nombre, String.CASE_INSENSITIVE_ORDER));

        List<LineaOrigen> origenes = new ArrayList<>();
        for (Object[] f : movimientos.cobrosPorOrigen(desde, hasta)) origenes.add(new LineaOrigen((String) f[0], n(f[1])));
        origenes.sort(Comparator.comparing(LineaOrigen::origen));

        Map<Integer, CategoriaGasto> cats = new HashMap<>();
        categorias.findAll().forEach(c -> cats.put(c.getId(), c));
        List<LineaCategoria> porCategoria = new ArrayList<>();
        for (Object[] f : movimientos.egresosPorCategoria(desde, hasta)) {
            CategoriaGasto c = f[0] == null ? null : cats.get((Integer) f[0]);
            porCategoria.add(new LineaCategoria((Integer) f[0], c == null ? "Sin categoría" : c.getNombre(), c == null ? null : c.getCodigoContable(), n(f[1])));
        }
        porCategoria.sort(Comparator.comparing(LineaCategoria::total).reversed());

        return new Flujo(ym.toString(), AVISO, lista, origenes, porCategoria, sIni, sCob, sEgr, sCob.subtract(sEgr), sFin, sTe.subtract(sTs));
    }
}
