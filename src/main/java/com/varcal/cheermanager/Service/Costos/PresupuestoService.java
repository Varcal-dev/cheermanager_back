package com.varcal.cheermanager.Service.Costos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Costos.PresupuestoGasto;
import com.varcal.cheermanager.Models.Funcionalidad.Auditoria;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.repository.Costos.CentroCostoRepository;
import com.varcal.cheermanager.repository.Costos.DistribucionCostoRepository;
import com.varcal.cheermanager.repository.Costos.PresupuestoGastoRepository;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;

/**
 * Presupuesto mensual de gastos contra lo real (F2 2.4). Una cifra por mes, categoria y (opcional) centro de costo.
 * Real = gastos NO anulados emitidos en el mes (total del gasto), repartidos por centro segun su reparto (2.1).
 * Alerta = el real pasa del presupuesto. Informe de gestion, no contable.
 *  - Por categoria: presupuesto = todas las lineas de la categoria (con o sin centro); real = total de la categoria.
 *  - Por categoria y centro: solo lineas con centro y el real repartido a ese centro; lo sin repartir sale como «sin asignar».
 */
@Service
public class PresupuestoService {
    public static final String AVISO = "Informe de gestión, no contable. El real son los gastos aprobados y no anulados por fecha de emisión; los pendientes de aprobación no cuentan.";
    private static final Pattern PERIODO = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final BigDecimal MAX = new BigDecimal("9999999999999.99");
    private static final int MAX_MESES = 24;

    public record Linea(Integer id, String periodo, Integer categoriaId, Integer centroId, BigDecimal monto) {
    }

    public record FilaCategoria(Integer categoriaId, String categoria, BigDecimal presupuesto, BigDecimal real, BigDecimal desviacion,
                                BigDecimal desviacionPct, boolean alerta, boolean sinPresupuesto) {
    }

    public record FilaDetalle(Integer categoriaId, String categoria, Integer centroId, String centro, BigDecimal presupuesto, BigDecimal real,
                              BigDecimal desviacion, BigDecimal desviacionPct, boolean alerta, boolean sinPresupuesto) {
    }

    public record Comparacion(String desde, String hasta, String aviso, List<FilaCategoria> categorias, List<FilaDetalle> detalle,
                              BigDecimal totalPresupuesto, BigDecimal totalReal, BigDecimal desviacion, BigDecimal desviacionPct, boolean alerta) {
    }

    private final PresupuestoGastoRepository presupuestos;
    private final CategoriaGastoRepository categorias;
    private final CentroCostoRepository centros;
    private final ObligacionRepository obligaciones;
    private final DistribucionCostoRepository distribuciones;
    private final AuditoriaService auditoria;

    public PresupuestoService(PresupuestoGastoRepository presupuestos, CategoriaGastoRepository categorias, CentroCostoRepository centros,
                              ObligacionRepository obligaciones, DistribucionCostoRepository distribuciones, AuditoriaService auditoria) {
        this.presupuestos = presupuestos;
        this.categorias = categorias;
        this.centros = centros;
        this.obligaciones = obligaciones;
        this.distribuciones = distribuciones;
        this.auditoria = auditoria;
    }

    private static YearMonth mes(String periodo) {
        if (periodo == null || !PERIODO.matcher(periodo).matches()) throw new IllegalArgumentException("El periodo debe ser AAAA-MM");
        return YearMonth.parse(periodo);
    }

    private static Linea aLinea(PresupuestoGasto p) {
        return new Linea(p.getId(), p.getPeriodo(), p.getCategoriaId(), p.getCentroId() == PresupuestoGasto.SIN_CENTRO ? null : p.getCentroId(), p.getMonto());
    }

    @Transactional(readOnly = true)
    public List<Linea> listarAnio(int anio) {
        if (anio < 2000 || anio > 2100) throw new IllegalArgumentException("Año no válido");
        return presupuestos.findByPeriodoBetweenOrderByPeriodoAscCategoriaIdAscCentroIdAsc(anio + "-01", anio + "-12").stream().map(PresupuestoService::aLinea).toList();
    }

    /** Fija la cifra de un mes para una categoria (y centro opcional). Monto 0 quita la linea. */
    @Transactional
    public Linea guardar(String periodo, Integer categoriaId, Integer centroId, BigDecimal monto) {
        mes(periodo);
        if (monto == null || monto.signum() < 0) throw new IllegalArgumentException("El monto no puede ser negativo");
        if (monto.compareTo(MAX) > 0) throw new IllegalArgumentException("El monto es demasiado grande");
        if (categoriaId == null || categorias.findById(categoriaId).isEmpty()) throw new IllegalArgumentException("Categoría no encontrada");
        if (centroId != null) {
            CentroCosto c = centros.findById(centroId).orElseThrow(() -> new IllegalArgumentException("Centro de costo no encontrado"));
            if (!Boolean.TRUE.equals(c.getActivo())) throw new IllegalArgumentException("El centro de costo está inactivo");
        }
        int centro = centroId == null ? PresupuestoGasto.SIN_CENTRO : centroId;
        BigDecimal valor = monto.setScale(2, RoundingMode.HALF_UP);
        var existente = presupuestos.findByPeriodoAndCategoriaIdAndCentroId(periodo, categoriaId, centro);
        if (valor.signum() == 0) {
            if (existente.isPresent()) {
                presupuestos.delete(existente.get());
                auditoria.registrarEvento("presupuestos_gasto", Auditoria.AccionEnum.DELETE, existente.get().getId(),
                        existente.get().getMonto().toPlainString(), periodo + " cat " + categoriaId + " centro " + centro);
            }
            return null;
        }
        PresupuestoGasto p = existente.orElseGet(PresupuestoGasto::new);
        String antes = p.getMonto() == null ? null : p.getMonto().toPlainString();
        p.setPeriodo(periodo);
        p.setCategoriaId(categoriaId);
        p.setCentroId(centro);
        p.setMonto(valor);
        PresupuestoGasto guardado = presupuestos.save(p);
        auditoria.registrarEvento("presupuestos_gasto", Auditoria.AccionEnum.UPDATE, guardado.getId(), antes,
                periodo + " cat " + categoriaId + " centro " + centro + " = " + valor.toPlainString());
        return aLinea(guardado);
    }

    /** Copia las lineas del mes a los meses siguientes del mismo año. Sin «sobrescribir» respeta lo ya presupuestado. Devuelve lineas escritas. */
    @Transactional
    public int copiarAlRestoDelAnio(String periodo, boolean sobrescribir) {
        YearMonth origen = mes(periodo);
        List<PresupuestoGasto> base = presupuestos.findByPeriodo(periodo);
        if (base.isEmpty()) throw new IllegalArgumentException("Ese mes no tiene presupuesto para copiar");
        int escritas = 0;
        for (int m = origen.getMonthValue() + 1; m <= 12; m++) {
            String destino = String.format("%d-%02d", origen.getYear(), m);
            for (PresupuestoGasto b : base) {
                var existente = presupuestos.findByPeriodoAndCategoriaIdAndCentroId(destino, b.getCategoriaId(), b.getCentroId());
                if (existente.isPresent() && !sobrescribir) continue;
                PresupuestoGasto p = existente.orElseGet(PresupuestoGasto::new);
                p.setPeriodo(destino);
                p.setCategoriaId(b.getCategoriaId());
                p.setCentroId(b.getCentroId());
                p.setMonto(b.getMonto());
                presupuestos.save(p);
                escritas++;
            }
        }
        auditoria.registrarEvento("presupuestos_gasto", Auditoria.AccionEnum.UPDATE, null, null,
                "copia de " + periodo + " al resto del año: " + escritas + " líneas" + (sobrescribir ? " (sobrescribiendo)" : ""));
        return escritas;
    }

    @Transactional(readOnly = true)
    public Comparacion comparar(String desde, String hasta) {
        YearMonth d = mes(desde), h = mes(hasta == null ? desde : hasta);
        if (h.isBefore(d)) throw new IllegalArgumentException("El mes final no puede ser anterior al inicial");
        if (java.time.temporal.ChronoUnit.MONTHS.between(d, h) + 1 > MAX_MESES) throw new IllegalArgumentException("Máximo " + MAX_MESES + " meses");
        LocalDate ini = d.atDay(1), fin = h.atEndOfMonth();

        Map<Integer, String> nombreCategoria = new HashMap<>();
        categorias.findAll().forEach(c -> nombreCategoria.put(c.getId(), c.getNombre()));
        Map<Integer, String> nombreCentro = new HashMap<>();
        centros.findAll().forEach(c -> nombreCentro.put(c.getId(), c.getNombre()));

        Map<Integer, BigDecimal> presCat = new TreeMap<>(Comparator.nullsFirst(Comparator.naturalOrder()));
        Map<String, BigDecimal> presDet = new TreeMap<>();
        for (PresupuestoGasto p : presupuestos.findByPeriodoBetweenOrderByPeriodoAscCategoriaIdAscCentroIdAsc(desde, hasta == null ? desde : hasta)) {
            presCat.merge(p.getCategoriaId(), p.getMonto(), BigDecimal::add);
            if (p.getCentroId() != PresupuestoGasto.SIN_CENTRO) presDet.merge(p.getCategoriaId() + "|" + p.getCentroId(), p.getMonto(), BigDecimal::add);
        }
        Map<Integer, BigDecimal> realCat = new HashMap<>();
        for (Object[] f : obligaciones.realPorCategoria(ini, fin)) realCat.merge((Integer) f[0], dos((BigDecimal) f[1]), BigDecimal::add);
        // real por (categoria, centro); lo repartido se resta del total de la categoria para saber lo «sin asignar»
        Map<String, BigDecimal> realDet = new TreeMap<>();
        Map<Integer, BigDecimal> repartidoCat = new HashMap<>();
        for (Object[] f : distribuciones.realPorCategoriaYCentro(ini, fin)) {
            Integer cat = (Integer) f[0];
            BigDecimal v = dos((BigDecimal) f[2]);
            realDet.merge(cat + "|" + f[1], v, BigDecimal::add);
            repartidoCat.merge(cat, v, BigDecimal::add);
        }

        List<FilaCategoria> filasCat = new ArrayList<>();
        java.util.TreeSet<Integer> cats = new java.util.TreeSet<>(Comparator.nullsFirst(Comparator.naturalOrder()));
        cats.addAll(presCat.keySet());
        cats.addAll(realCat.keySet());
        BigDecimal totalPres = BigDecimal.ZERO, totalReal = BigDecimal.ZERO;
        for (Integer c : cats) {
            BigDecimal pres = dos(presCat.get(c)), real = realCat.getOrDefault(c, BigDecimal.ZERO);
            totalPres = totalPres.add(pres);
            totalReal = totalReal.add(real);
            filasCat.add(new FilaCategoria(c, c == null ? "Sin categoría" : nombreCategoria.getOrDefault(c, "Categoría " + c), pres, real,
                    real.subtract(pres), pct(real.subtract(pres), pres), real.compareTo(pres) > 0, pres.signum() == 0));
        }
        filasCat.sort(Comparator.comparing(FilaCategoria::desviacion).reversed());

        List<FilaDetalle> filasDet = new ArrayList<>();
        java.util.TreeSet<String> claves = new java.util.TreeSet<>(presDet.keySet());
        claves.addAll(realDet.keySet());
        for (String clave : claves) {
            String[] partes = clave.split("\\|");
            Integer cat = "null".equals(partes[0]) ? null : Integer.valueOf(partes[0]);
            Integer centro = Integer.valueOf(partes[1]);
            BigDecimal pres = dos(presDet.get(clave)), real = realDet.getOrDefault(clave, BigDecimal.ZERO);
            filasDet.add(detalle(cat, nombreCategoria, centro, nombreCentro.getOrDefault(centro, "Centro " + centro), pres, real));
        }
        // lo del gasto que no tiene reparto
        for (Map.Entry<Integer, BigDecimal> e : realCat.entrySet()) {
            BigDecimal sin = e.getValue().subtract(repartidoCat.getOrDefault(e.getKey(), BigDecimal.ZERO));
            if (sin.signum() > 0) filasDet.add(detalle(e.getKey(), nombreCategoria, null, "Sin asignar", BigDecimal.ZERO, sin));
        }
        filasDet.sort(Comparator.comparing(FilaDetalle::desviacion).reversed());

        BigDecimal desv = totalReal.subtract(totalPres);
        return new Comparacion(desde, hasta == null ? desde : hasta, AVISO, filasCat, filasDet, totalPres, totalReal, desv, pct(desv, totalPres), totalReal.compareTo(totalPres) > 0);
    }

    private static FilaDetalle detalle(Integer cat, Map<Integer, String> nombres, Integer centro, String nombreCentro, BigDecimal pres, BigDecimal real) {
        BigDecimal desv = real.subtract(pres);
        return new FilaDetalle(cat, cat == null ? "Sin categoría" : nombres.getOrDefault(cat, "Categoría " + cat), centro, nombreCentro, pres, real,
                desv, pct(desv, pres), real.compareTo(pres) > 0, pres.signum() == 0);
    }

    private static BigDecimal dos(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    /** desviacion / presupuesto en %, un decimal; null si no hay presupuesto. */
    private static BigDecimal pct(BigDecimal desviacion, BigDecimal presupuesto) {
        if (presupuesto == null || presupuesto.signum() == 0) return null;
        return desviacion.multiply(CIEN).divide(presupuesto, 1, RoundingMode.HALF_UP);
    }
}
