package com.varcal.cheermanager.Service.Persona;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Funcionalidad.Auditoria;
import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.HoraEntrenador;
import com.varcal.cheermanager.Models.Personas.VinculoPersonal;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.Service.Gastos.GastoService;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.HoraEntrenadorRepository;

/**
 * Pago de horas del personal (F3 3.2). Las horas sin pagar de un entrenador en un rango se valoran con el vinculo vigente
 * de cada dia (solo vinculos con valor por HORA y con tercero) y, al confirmar, nace UN gasto por tercero. Reglas:
 *  - Una hora no se paga dos veces: cada hora guarda el gasto que la pago (horas_entrenador.obligacion_id) y se toma con
 *    bloqueo; anular el gasto la libera.
 *  - El valor de cada hora queda fijo (foto del valor pactado al liquidar).
 *  - El costo se reparte por el grupo de cada hora; las horas sin grupo van a Administracion.
 * Las retenciones y la nomina de la relacion laboral las lleva el contador: el gasto sale sin IVA ni retenciones.
 */
@Service
public class LiquidacionHorasService {
    static final int MAX_DIAS = 366;
    static final java.util.Set<String> SOPORTES = java.util.Set.of(Obligacion.CUENTA_COBRO, Obligacion.DOCUMENTO_SOPORTE,
            Obligacion.RECIBO, Obligacion.SIN_SOPORTE);

    public record Solicitud(Integer entrenadorId, LocalDate desde, LocalDate hasta, String tipoSoporte, String numeroSoporte,
            LocalDate fechaVencimiento) {
    }

    /** motivo != null: la hora no se liquida y el motivo dice por que. */
    public record Linea(Integer horaId, LocalDate fecha, Integer grupoId, BigDecimal horas, Integer vinculoId, String modalidad,
            Integer terceroId, BigDecimal valorHora, BigDecimal importe, String motivo) {
    }

    public record PorTercero(Integer terceroId, String tercero, BigDecimal horas, BigDecimal total) {
    }

    public record Vista(Integer entrenadorId, String entrenador, LocalDate desde, LocalDate hasta, List<Linea> lineas,
            List<PorTercero> gastos, BigDecimal horasLiquidables, BigDecimal total, BigDecimal horasExcluidas) {
    }

    public record Resultado(List<GastoService.ObligacionDTO> gastos, BigDecimal horas, BigDecimal total) {
    }

    private final HoraEntrenadorRepository horas;
    private final EntrenadorRepository entrenadores;
    private final TerceroRepository terceros;
    private final GrupoEntrenamientoRepository grupos;
    private final VinculoPersonalService vinculos;
    private final GastoService gastos;
    private final CentroCostoService centros;
    private final AuditoriaService auditoria;

    public LiquidacionHorasService(HoraEntrenadorRepository horas, EntrenadorRepository entrenadores, TerceroRepository terceros,
            GrupoEntrenamientoRepository grupos, VinculoPersonalService vinculos, GastoService gastos, CentroCostoService centros,
            AuditoriaService auditoria) {
        this.horas = horas;
        this.entrenadores = entrenadores;
        this.terceros = terceros;
        this.grupos = grupos;
        this.vinculos = vinculos;
        this.gastos = gastos;
        this.centros = centros;
        this.auditoria = auditoria;
    }

    protected LocalDate hoy() {
        return SuscripcionService.hoy();
    }

    /** Crea el gasto; las pruebas lo reemplazan. */
    protected GastoService.ObligacionDTO crearGasto(GastoService.ObligacionRequest req) {
        return gastos.crear(req).obligacion();
    }

    /** Reparto por centro del gasto: centro -> valor. Las pruebas lo reemplazan. */
    protected Integer centroDe(Integer grupoId) {
        if (grupoId != null) {
            var g = grupos.findById(grupoId).orElse(null);
            if (g != null) return centros.centroDeGrupo(grupoId, g.getNombre()).getId();
        }
        return centros.centroAdministracion().getId();
    }

    @Transactional(readOnly = true)
    public Vista vistaPrevia(Integer entrenadorId, LocalDate desde, LocalDate hasta) {
        Entrenador e = validar(entrenadorId, desde, hasta);
        List<Linea> lineas = valorar(horas.findByEntrenadorIdAndFechaBetweenAndObligacionIdIsNullOrderByFechaAscIdAsc(entrenadorId, desde, hasta));
        return vista(e, desde, hasta, lineas);
    }

    @Transactional
    public Resultado liquidar(Solicitud s) {
        if (s == null) throw new IllegalArgumentException("Faltan los datos de la liquidación");
        Entrenador e = validar(s.entrenadorId(), s.desde(), s.hasta());
        if (s.hasta().isAfter(hoy())) throw new IllegalArgumentException("No se liquidan fechas futuras");
        String tipo = s.tipoSoporte() == null ? Obligacion.CUENTA_COBRO : s.tipoSoporte().trim().toUpperCase();
        if (!SOPORTES.contains(tipo)) throw new IllegalArgumentException("Tipo de soporte no válido para el pago de horas");
        LocalDate hoy = hoy();
        LocalDate vence = s.fechaVencimiento() == null ? hoy : s.fechaVencimiento();
        // Bloqueo: dos liquidaciones simultaneas no pueden tomar la misma hora.
        List<HoraEntrenador> libres = horas.libresParaLiquidar(s.entrenadorId(), s.desde(), s.hasta());
        Map<Integer, HoraEntrenador> porId = new HashMap<>();
        for (HoraEntrenador h : libres) porId.put(h.getId(), h);
        List<Linea> lineas = valorar(libres);
        Map<Integer, List<Linea>> porTercero = new LinkedHashMap<>();
        for (Linea l : lineas) if (l.motivo() == null) porTercero.computeIfAbsent(l.terceroId(), k -> new ArrayList<>()).add(l);
        if (porTercero.isEmpty()) throw new IllegalStateException("No hay horas por liquidar en ese rango (revisa el vínculo por hora y su tercero)");

        List<GastoService.ObligacionDTO> creados = new ArrayList<>();
        BigDecimal horasTotal = BigDecimal.ZERO, total = BigDecimal.ZERO;
        for (var entrada : porTercero.entrySet()) {
            List<Linea> ls = entrada.getValue();
            BigDecimal sub = ls.stream().map(Linea::importe).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal hrs = ls.stream().map(Linea::horas).reduce(BigDecimal.ZERO, BigDecimal::add);
            Map<Integer, BigDecimal> porCentro = new LinkedHashMap<>();
            for (Linea l : ls) porCentro.merge(centroDe(l.grupoId()), l.importe(), BigDecimal::add);
            List<CentroCostoService.LineaRequest> reparto = porCentro.entrySet().stream()
                    .map(c -> new CentroCostoService.LineaRequest(c.getKey(), null, c.getValue())).toList();
            String nombre = nombre(e);
            String concepto = "Horas dictadas " + s.desde() + " a " + s.hasta() + " - " + nombre;
            if (concepto.length() > 200) concepto = concepto.substring(0, 200);
            String numero = s.numeroSoporte() == null || s.numeroSoporte().isBlank() ? null : s.numeroSoporte().trim();
            GastoService.ObligacionDTO g = crearGasto(new GastoService.ObligacionRequest(entrada.getKey(), null, concepto, hoy, vence,
                    sub, BigDecimal.ZERO, BigDecimal.ZERO, tipo, numero, null, null, reparto));
            for (Linea l : ls) {
                HoraEntrenador h = porId.get(l.horaId());
                h.setObligacionId(g.id());
                h.setValorHora(l.valorHora());
                h.setVinculoId(l.vinculoId());
                horas.save(h);
            }
            auditoria.registrarEvento("horas_entrenador", Auditoria.AccionEnum.UPDATE, null, null,
                    "liquidadas " + hrs.toPlainString() + " h de " + nombre + " (" + s.desde() + " a " + s.hasta() + ") en el gasto " + g.id()
                            + " por " + sub.toPlainString());
            creados.add(g);
            horasTotal = horasTotal.add(hrs);
            total = total.add(sub);
        }
        return new Resultado(creados, horasTotal, total);
    }

    // ---------------------------------------------------------------------------------------------------------------

    private Entrenador validar(Integer entrenadorId, LocalDate desde, LocalDate hasta) {
        Entrenador e = entrenadorId == null ? null : entrenadores.findById(entrenadorId).orElse(null);
        if (e == null) throw new IllegalArgumentException("Entrenador no encontrado");
        if (desde == null || hasta == null || hasta.isBefore(desde)) throw new IllegalArgumentException("Indica un rango válido (desde <= hasta)");
        if (ChronoUnit.DAYS.between(desde, hasta) > MAX_DIAS) throw new IllegalArgumentException("El rango no puede pasar de un año");
        return e;
    }

    /** Valora cada hora con el vinculo vigente de su fecha; la que no se puede liquidar lleva el motivo. */
    List<Linea> valorar(List<HoraEntrenador> libres) {
        Map<LocalDate, java.util.Optional<VinculoPersonal>> cache = new HashMap<>();
        List<Linea> r = new ArrayList<>();
        for (HoraEntrenador h : libres) {
            var v = cache.computeIfAbsent(h.getFecha(), f -> vinculos.vigente(h.getEntrenadorId(), f));
            if (v.isEmpty()) {
                r.add(sin(h, null, "Sin vínculo vigente ese día"));
            } else if (!"HORA".equals(v.get().getUnidad())) {
                r.add(sin(h, v.get(), "El vínculo se paga por " + ("SESION".equals(v.get().getUnidad()) ? "sesión" : "mes") + ", no por horas"));
            } else if (v.get().getTerceroId() == null) {
                r.add(sin(h, v.get(), "El vínculo no tiene tercero a quien pagarle"));
            } else {
                BigDecimal importe = h.getHoras().multiply(v.get().getValor()).setScale(2, RoundingMode.HALF_UP);
                r.add(new Linea(h.getId(), h.getFecha(), h.getGrupoId(), h.getHoras(), v.get().getId(), v.get().getModalidad(),
                        v.get().getTerceroId(), v.get().getValor(), importe, null));
            }
        }
        return r;
    }

    private static Linea sin(HoraEntrenador h, VinculoPersonal v, String motivo) {
        return new Linea(h.getId(), h.getFecha(), h.getGrupoId(), h.getHoras(), v == null ? null : v.getId(), v == null ? null : v.getModalidad(),
                v == null ? null : v.getTerceroId(), null, null, motivo);
    }

    private Vista vista(Entrenador e, LocalDate desde, LocalDate hasta, List<Linea> lineas) {
        Map<Integer, BigDecimal[]> acum = new LinkedHashMap<>();
        BigDecimal liquidables = BigDecimal.ZERO, total = BigDecimal.ZERO, excluidas = BigDecimal.ZERO;
        for (Linea l : lineas) {
            if (l.motivo() != null) {
                excluidas = excluidas.add(l.horas());
                continue;
            }
            BigDecimal[] a = acum.computeIfAbsent(l.terceroId(), k -> new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO });
            a[0] = a[0].add(l.horas());
            a[1] = a[1].add(l.importe());
            liquidables = liquidables.add(l.horas());
            total = total.add(l.importe());
        }
        List<PorTercero> gastos = new ArrayList<>();
        for (var en : acum.entrySet()) {
            String nombre = terceros.findById(en.getKey()).map(Tercero::getNombre).orElse("#" + en.getKey());
            gastos.add(new PorTercero(en.getKey(), nombre, en.getValue()[0], en.getValue()[1]));
        }
        return new Vista(e.getId(), nombre(e), desde, hasta, lineas, gastos, liquidables, total, excluidas);
    }

    private static String nombre(Entrenador e) {
        return e.getPersona().getNombre() + " " + e.getPersona().getApellidos();
    }
}
