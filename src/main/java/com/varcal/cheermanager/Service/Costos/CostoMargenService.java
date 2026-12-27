package com.varcal.cheermanager.Service.Costos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.repository.Costos.CentroCostoRepository;
import com.varcal.cheermanager.repository.Costos.DistribucionCostoRepository;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.TemporadaRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

/**
 * Costo y margen por centro (grupo, evento, administracion...), por deportista y por temporada (F2 2.3).
 *  - Ingreso: facturas NO anuladas emitidas en el rango, segun el reparto fijado al emitir (2.2).
 *  - Costo: gastos NO anulados emitidos en el rango (pagados o no), segun su reparto (2.1).
 *  - Lo que no tiene reparto sale como «sin asignar»: centros + sin asignar = total, siempre.
 *  - Por deportista (ESTIMACION): su ingreso real y el costo de cada grupo en el que estuvo, dividido en partes iguales
 *    entre quienes pasaron por el grupo en el rango. El costo de centros que no son grupo no se reparte a deportistas.
 * Informe de gestion, no contable.
 */
@Service
public class CostoMargenService {
    public static final String AVISO = "Informe de gestión, no contable. El costo solo incluye gastos aprobados. El costo por deportista es una estimación: el costo de su grupo en partes iguales.";
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final long MAX_DIAS = 366L * 5;

    public record LineaCentro(Integer centroId, String nombre, String tipo, BigDecimal ingreso, BigDecimal costo, BigDecimal margen, BigDecimal margenPct) {
    }

    public record LineaDeportista(Integer deportistaId, String nombre, List<String> grupos, BigDecimal ingreso, BigDecimal costoEstimado,
                                  BigDecimal margenEstimado) {
    }

    public record Informe(LocalDate desde, LocalDate hasta, Integer temporadaId, String temporadaNombre, String aviso,
                          List<LineaCentro> centros, BigDecimal ingresoSinAsignar, BigDecimal costoSinAsignar,
                          BigDecimal totalIngreso, BigDecimal totalCosto, BigDecimal margenTotal, BigDecimal margenTotalPct,
                          BigDecimal recaudado, List<LineaDeportista> deportistas, BigDecimal costoNoAtribuidoADeportistas) {
    }

    private final DistribucionCostoRepository distribuciones;
    private final CentroCostoRepository centros;
    private final FacturaRepository facturas;
    private final PagoRepository pagos;
    private final ObligacionRepository obligaciones;
    private final DeportistaPerteneceGrupoRepository membresias;
    private final DeportistaRepository deportistas;
    private final TemporadaRepository temporadas;

    public CostoMargenService(DistribucionCostoRepository distribuciones, CentroCostoRepository centros, FacturaRepository facturas,
                              PagoRepository pagos, ObligacionRepository obligaciones, DeportistaPerteneceGrupoRepository membresias,
                              DeportistaRepository deportistas, TemporadaRepository temporadas) {
        this.distribuciones = distribuciones;
        this.centros = centros;
        this.facturas = facturas;
        this.pagos = pagos;
        this.obligaciones = obligaciones;
        this.membresias = membresias;
        this.deportistas = deportistas;
        this.temporadas = temporadas;
    }

    /** Con temporadaId usa las fechas de la temporada; si no, desde y hasta (hasta = hoy si falta). */
    @Transactional(readOnly = true)
    public Informe informe(Integer temporadaId, LocalDate desde, LocalDate hasta) {
        String temporadaNombre = null;
        if (temporadaId != null) {
            var t = temporadas.findById(temporadaId).orElseThrow(() -> new IllegalArgumentException("Temporada no encontrada"));
            desde = t.getFechaInicio();
            hasta = t.getFechaFin();
            temporadaNombre = t.getNombre();
        } else {
            if (desde == null) throw new IllegalArgumentException("Indica la fecha desde o una temporada");
            if (hasta == null) hasta = SuscripcionService.hoy();
        }
        if (hasta.isBefore(desde)) throw new IllegalArgumentException("La fecha hasta no puede ser anterior a la fecha desde");
        if (java.time.temporal.ChronoUnit.DAYS.between(desde, hasta) > MAX_DIAS) throw new IllegalArgumentException("El rango no puede pasar de 5 años");

        Map<Integer, BigDecimal> ingreso = aMapa(distribuciones.ingresoPorCentro(desde, hasta));
        Map<Integer, BigDecimal> costo = aMapa(distribuciones.costoPorCentro(desde, hasta));
        BigDecimal totalIngreso = dos(facturas.totalFacturado(desde, hasta));
        BigDecimal totalCosto = dos(obligaciones.totalEmitido(desde, hasta));

        Map<Integer, CentroCosto> catalogo = new HashMap<>();
        centros.findAll().forEach(c -> catalogo.put(c.getId(), c));
        TreeSet<Integer> ids = new TreeSet<>();
        ids.addAll(ingreso.keySet());
        ids.addAll(costo.keySet());

        List<LineaCentro> lineas = new ArrayList<>();
        BigDecimal asignadoIngreso = BigDecimal.ZERO, asignadoCosto = BigDecimal.ZERO;
        for (Integer id : ids) {
            CentroCosto c = catalogo.get(id);
            BigDecimal i = ingreso.getOrDefault(id, BigDecimal.ZERO), k = costo.getOrDefault(id, BigDecimal.ZERO);
            asignadoIngreso = asignadoIngreso.add(i);
            asignadoCosto = asignadoCosto.add(k);
            lineas.add(new LineaCentro(id, c == null ? "Centro " + id : c.getNombre(), c == null ? null : c.getTipo(), i, k, i.subtract(k), pct(i.subtract(k), i)));
        }
        lineas.sort(Comparator.comparing(LineaCentro::margen));

        BigDecimal margenTotal = totalIngreso.subtract(totalCosto);
        List<LineaDeportista> porDeportista = new ArrayList<>();
        BigDecimal atribuido = atribuirADeportistas(desde, hasta, catalogo, costo, aMapa(facturas.facturadoPorPersona(desde, hasta)), porDeportista);

        return new Informe(desde, hasta, temporadaId, temporadaNombre, AVISO, lineas,
                totalIngreso.subtract(asignadoIngreso), totalCosto.subtract(asignadoCosto), totalIngreso, totalCosto, margenTotal,
                pct(margenTotal, totalIngreso), dos(pagos.recaudadoDeFacturasEmitidas(desde, hasta)), porDeportista, totalCosto.subtract(atribuido));
    }

    /** Llena la lista por deportista y devuelve cuanto costo se atribuyo a deportistas (el resto queda «no atribuido»). */
    private BigDecimal atribuirADeportistas(LocalDate desde, LocalDate hasta, Map<Integer, CentroCosto> catalogo, Map<Integer, BigDecimal> costo,
                                            Map<Integer, BigDecimal> ingresoPorPersona, List<LineaDeportista> salida) {
        Map<Integer, List<DeportistaPerteneceGrupo>> porGrupo = new HashMap<>();
        for (DeportistaPerteneceGrupo m : membresias.solapadasConRango(desde, hasta)) {
            porGrupo.computeIfAbsent(m.getGrupo().getId(), k -> new ArrayList<>()).add(m);
        }
        Map<Integer, BigDecimal> costoDeportista = new HashMap<>();
        Map<Integer, TreeSet<String>> gruposDeportista = new HashMap<>();
        BigDecimal atribuido = BigDecimal.ZERO;
        for (Map.Entry<Integer, BigDecimal> e : costo.entrySet()) {
            CentroCosto c = catalogo.get(e.getKey());
            if (c == null || !CentroCosto.GRUPO.equals(c.getTipo()) || c.getGrupoId() == null) continue;
            List<DeportistaPerteneceGrupo> ms = porGrupo.getOrDefault(c.getGrupoId(), List.of());
            List<Integer> miembros = ms.stream().map(m -> m.getDeportista().getId()).distinct().sorted().toList();
            if (miembros.isEmpty() || e.getValue().signum() == 0) continue;
            BigDecimal parte = e.getValue().divide(BigDecimal.valueOf(miembros.size()), 2, RoundingMode.DOWN);
            BigDecimal resto = e.getValue().subtract(parte.multiply(BigDecimal.valueOf(miembros.size())));
            for (int i = 0; i < miembros.size(); i++) {
                costoDeportista.merge(miembros.get(i), i == 0 ? parte.add(resto) : parte, BigDecimal::add);
                gruposDeportista.computeIfAbsent(miembros.get(i), k -> new TreeSet<>()).add(c.getNombre());
            }
            atribuido = atribuido.add(e.getValue());
        }
        Map<Integer, Deportista> porPersona = new LinkedHashMap<>();
        Map<Integer, Deportista> porId = new HashMap<>();
        for (Deportista d : deportistas.findAll()) {
            porId.put(d.getId(), d);
            if (d.getPersona() != null) porPersona.put(d.getPersona().getId(), d);
        }
        Map<Integer, BigDecimal> ingresoDeportista = new HashMap<>();
        ingresoPorPersona.forEach((personaId, v) -> {
            Deportista d = porPersona.get(personaId);
            if (d != null) ingresoDeportista.merge(d.getId(), v, BigDecimal::add);
        });
        TreeSet<Integer> todos = new TreeSet<>(costoDeportista.keySet());
        todos.addAll(ingresoDeportista.keySet());
        for (Integer id : todos) {
            Deportista d = porId.get(id);
            if (d == null) continue;
            BigDecimal i = ingresoDeportista.getOrDefault(id, BigDecimal.ZERO), k = costoDeportista.getOrDefault(id, BigDecimal.ZERO);
            String nombre = d.getPersona() == null ? "Deportista " + id : (d.getPersona().getNombre() + " " + d.getPersona().getApellidos()).trim();
            salida.add(new LineaDeportista(id, nombre, List.copyOf(gruposDeportista.getOrDefault(id, new TreeSet<>())), i, k, i.subtract(k)));
        }
        salida.sort(Comparator.comparing(LineaDeportista::margenEstimado));
        return atribuido;
    }

    private static Map<Integer, BigDecimal> aMapa(List<Object[]> filas) {
        Map<Integer, BigDecimal> m = new HashMap<>();
        for (Object[] f : filas) m.merge((Integer) f[0], dos((BigDecimal) f[1]), BigDecimal::add);
        return m;
    }

    private static BigDecimal dos(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    /** margen / ingreso en %, con un decimal; null si no hay ingreso. */
    private static BigDecimal pct(BigDecimal margen, BigDecimal ingreso) {
        if (ingreso == null || ingreso.signum() == 0) return null;
        return margen.multiply(CIEN).divide(ingreso, 1, RoundingMode.HALF_UP);
    }
}
