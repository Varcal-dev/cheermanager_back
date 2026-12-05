package com.varcal.cheermanager.Service.Gastos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.GastoRecurrente;
import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.GastoRecurrenteRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;

/**
 * Gastos recurrentes (F1 1.5). Una plantilla genera la obligacion de cada periodo (cada 1, 2, 3, 6 o 12 meses). La
 * generacion es IDEMPOTENTE: la clave unica (club, plantilla, periodo) impide duplicar un periodo aunque el trabajo
 * corra dos veces. Si el servidor estuvo apagado, se ponen al dia los periodos faltantes (maximo 12). Un periodo
 * rechazado o anulado no se vuelve a generar.
 */
@Service
public class GastoRecurrenteService {

    public static final int MAX_ATRASADOS = 12;
    private static final List<String> TIPOS_SOPORTE = List.of(Obligacion.DOCUMENTO_SOPORTE, Obligacion.CUENTA_COBRO,
            Obligacion.RECIBO, Obligacion.SIN_SOPORTE);

    public record RecurrenteRequest(Integer terceroId, Integer categoriaId, String concepto, BigDecimal subtotal,
                                    BigDecimal iva, BigDecimal retenciones, String tipoSoporte, Integer cadaMeses,
                                    Integer diaMes, Integer diasParaPagar, LocalDate desde, LocalDate hasta,
                                    Boolean requiereAprobacion, Boolean activa,
                                    List<com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaRequest> reparto) {
        /** Sin reparto (null): al crear no guarda reparto; al actualizar no toca el que tenga. */
        public RecurrenteRequest(Integer terceroId, Integer categoriaId, String concepto, BigDecimal subtotal, BigDecimal iva,
                                 BigDecimal retenciones, String tipoSoporte, Integer cadaMeses, Integer diaMes, Integer diasParaPagar,
                                 LocalDate desde, LocalDate hasta, Boolean requiereAprobacion, Boolean activa) {
            this(terceroId, categoriaId, concepto, subtotal, iva, retenciones, tipoSoporte, cadaMeses, diaMes, diasParaPagar,
                    desde, hasta, requiereAprobacion, activa, null);
        }
    }

    public record RecurrenteDTO(Integer id, Integer terceroId, String terceroNombre, Integer categoriaId,
                                String categoriaNombre, String concepto, BigDecimal subtotal, BigDecimal iva,
                                BigDecimal retenciones, BigDecimal total, String tipoSoporte, Integer cadaMeses,
                                Integer diaMes, Integer diasParaPagar, LocalDate desde, LocalDate hasta,
                                Boolean requiereAprobacion, Boolean activa, String ultimoPeriodo, String proximoPeriodo,
                                List<com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaDTO> reparto) {
    }

    private final GastoRecurrenteRepository recurrentes;
    private final ObligacionRepository obligaciones;
    private final TerceroRepository terceros;
    private final CategoriaGastoRepository categorias;

    private final com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService periodos;
    private final com.varcal.cheermanager.Service.Costos.CentroCostoService centros;

    public GastoRecurrenteService(GastoRecurrenteRepository recurrentes, ObligacionRepository obligaciones,
                                  TerceroRepository terceros, CategoriaGastoRepository categorias,
                                  com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService periodos,
                                  com.varcal.cheermanager.Service.Costos.CentroCostoService centros) {
        this.periodos = periodos;
        this.centros = centros;
        this.recurrentes = recurrentes;
        this.obligaciones = obligaciones;
        this.terceros = terceros;
        this.categorias = categorias;
    }

    // ---------------- Plantillas ----------------

    @Transactional(readOnly = true)
    public List<RecurrenteDTO> listar() {
        return recurrentes.findAllByOrderByIdDesc().stream().map(this::aDto).toList();
    }

    @Transactional
    public RecurrenteDTO crear(RecurrenteRequest req) {
        GastoRecurrente r = new GastoRecurrente();
        aplicar(r, req);
        r.setActiva(req.activa() == null || req.activa());
        r.setCreadoPor(FacturaService.usuarioActualId());
        r.setCreadoEn(LocalDateTime.now());
        r = recurrentes.save(r);
        if (req.reparto() != null) centros.reemplazar(com.varcal.cheermanager.Models.Costos.DistribucionCosto.RECURRENTE, r.getId(), null, req.reparto());
        return aDto(r);
    }

    /** Los cambios aplican a los periodos que aun no se han generado; los ya generados no se tocan. */
    @Transactional
    public RecurrenteDTO actualizar(Integer id, RecurrenteRequest req) {
        GastoRecurrente r = recurrentes.findById(id == null ? -1 : id)
                .orElseThrow(() -> new IllegalArgumentException("Gasto recurrente no encontrado"));
        aplicar(r, req);
        if (req.activa() != null) r.setActiva(req.activa());
        r = recurrentes.save(r);
        // null = no tocar el reparto; lista vacia = quitarlo. Solo afecta a los gastos que se generen desde ahora.
        if (req.reparto() != null) centros.reemplazar(com.varcal.cheermanager.Models.Costos.DistribucionCosto.RECURRENTE, r.getId(), null, req.reparto());
        return aDto(r);
    }

    private void aplicar(GastoRecurrente r, RecurrenteRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del gasto recurrente");
        Tercero t = terceros.findById(req.terceroId() == null ? -1 : req.terceroId())
                .orElseThrow(() -> new IllegalArgumentException("El tercero no existe en este club"));
        if (!Boolean.TRUE.equals(t.getActivo())) throw new IllegalArgumentException("El tercero «" + t.getNombre() + "» está inactivo");
        if (req.categoriaId() != null) {
            CategoriaGasto c = categorias.findById(req.categoriaId())
                    .orElseThrow(() -> new IllegalArgumentException("La categoría no existe en este club"));
            if (!Boolean.TRUE.equals(c.getActiva())) throw new IllegalArgumentException("La categoría «" + c.getNombre() + "» está inactiva");
        }
        String concepto = req.concepto() == null ? "" : req.concepto().trim();
        if (concepto.length() < 3 || concepto.length() > 190) {
            throw new IllegalArgumentException("El concepto es obligatorio (entre 3 y 190 caracteres)");
        }
        String tipo = req.tipoSoporte() == null ? "" : req.tipoSoporte().trim().toUpperCase();
        if (!TIPOS_SOPORTE.contains(tipo)) {
            throw new IllegalArgumentException("Tipo de soporte no válido para un gasto recurrente (la factura electrónica se registra en cada gasto)");
        }
        int cada = req.cadaMeses() == null ? 1 : req.cadaMeses();
        if (!GastoRecurrente.FRECUENCIAS.contains(cada)) throw new IllegalArgumentException("La frecuencia debe ser cada 1, 2, 3, 6 o 12 meses");
        int dia = req.diaMes() == null ? 1 : req.diaMes();
        if (dia < 1 || dia > 31) throw new IllegalArgumentException("El día del mes debe estar entre 1 y 31");
        int dias = req.diasParaPagar() == null ? 0 : req.diasParaPagar();
        if (dias < 0 || dias > 365) throw new IllegalArgumentException("Los días para pagar deben estar entre 0 y 365");
        if (req.desde() == null) throw new IllegalArgumentException("Indica desde cuándo se genera");
        if (req.hasta() != null && req.hasta().isBefore(req.desde())) throw new IllegalArgumentException("«Hasta» no puede ser anterior a «desde»");
        Obligacion molde = new Obligacion();
        GastoService.aplicarMontos(molde, req.subtotal(), req.iva(), req.retenciones());
        r.setTerceroId(t.getId());
        r.setCategoriaId(req.categoriaId());
        r.setConcepto(concepto);
        r.setSubtotal(molde.getSubtotal());
        r.setIva(molde.getIva());
        r.setRetenciones(molde.getRetenciones());
        r.setTipoSoporte(tipo);
        r.setCadaMeses(cada);
        r.setDiaMes(dia);
        r.setDiasParaPagar(dias);
        r.setDesde(req.desde());
        r.setHasta(req.hasta());
        r.setRequiereAprobacion(Boolean.TRUE.equals(req.requiereAprobacion()));
    }

    // ---------------- Generacion ----------------

    @Transactional(readOnly = true)
    public List<Integer> idsActivos() {
        return recurrentes.findByActivaTrue().stream().map(GastoRecurrente::getId).toList();
    }

    /** Fecha del periodo en que se causa el gasto (el dia del mes se ajusta al ultimo dia si el mes es mas corto). */
    static LocalDate causacion(YearMonth periodo, int diaMes) {
        return periodo.atDay(Math.min(diaMes, periodo.lengthOfMonth()));
    }

    /** Periodos que ya tocaban a {@code hoy}, del mas antiguo al mas reciente (sin limite de atraso). */
    static List<YearMonth> periodosVencidos(GastoRecurrente r, LocalDate hoy) {
        List<YearMonth> lista = new ArrayList<>();
        YearMonth p = YearMonth.from(r.getDesde());
        YearMonth fin = r.getHasta() == null ? null : YearMonth.from(r.getHasta());
        for (int i = 0; i < 2400; i++) {
            if (fin != null && p.isAfter(fin)) break;
            if (causacion(p, r.getDiaMes()).isAfter(hoy)) break;
            lista.add(p);
            p = p.plusMonths(r.getCadaMeses());
        }
        return lista;
    }

    /**
     * Genera las obligaciones faltantes de una plantilla activa (maximo {@link #MAX_ATRASADOS} periodos atras).
     * Devuelve cuantas creo. Lanza si el tercero o la categoria ya no estan activos.
     */
    @Transactional
    public int generar(Integer recurrenteId, LocalDate hoy) {
        GastoRecurrente r = recurrentes.findById(recurrenteId == null ? -1 : recurrenteId).orElse(null);
        if (r == null || !Boolean.TRUE.equals(r.getActiva())) return 0;
        List<YearMonth> vencidos = periodosVencidos(r, hoy);
        if (vencidos.size() > MAX_ATRASADOS) vencidos = vencidos.subList(vencidos.size() - MAX_ATRASADOS, vencidos.size());
        int creadas = 0;
        for (YearMonth p : vencidos) {
            if (obligaciones.existsByRecurrenteIdAndPeriodo(r.getId(), p.toString())) continue;
            // Un mes ya entregado al contador no recibe gastos nuevos: se generara cuando se reabra (o no, si se decide asi).
            if (periodos.estaEntregado(YearMonth.from(causacion(p, r.getDiaMes())))) continue;
            Tercero t = terceros.findById(r.getTerceroId()).orElse(null);
            if (t == null || !Boolean.TRUE.equals(t.getActivo())) {
                throw new IllegalStateException("El tercero del gasto recurrente «" + r.getConcepto() + "» está inactivo");
            }
            LocalDate emision = causacion(p, r.getDiaMes());
            Obligacion o = new Obligacion();
            o.setTerceroId(r.getTerceroId());
            o.setCategoriaId(r.getCategoriaId());
            o.setConcepto(r.getConcepto() + " · " + p);
            o.setFechaEmision(emision);
            o.setFechaVencimiento(emision.plusDays(r.getDiasParaPagar()));
            o.setSubtotal(r.getSubtotal());
            o.setIva(r.getIva());
            o.setRetenciones(r.getRetenciones());
            o.setTotal(r.getSubtotal().add(r.getIva()).subtract(r.getRetenciones()));
            o.setTipoSoporte(r.getTipoSoporte());
            o.setRecurrenteId(r.getId());
            o.setPeriodo(p.toString());
            o.setEstadoAprobacion(Boolean.TRUE.equals(r.getRequiereAprobacion()) ? Obligacion.PENDIENTE : Obligacion.APROBADA);
            o.setCreadoEn(LocalDateTime.now());
            o = obligaciones.saveAndFlush(o);
            centros.heredarDePlantilla(r.getId(), o.getId(), o.getTotal());
            creadas++;
        }
        return creadas;
    }

    private RecurrenteDTO aDto(GastoRecurrente r) {
        Tercero t = terceros.findById(r.getTerceroId()).orElse(null);
        String cat = r.getCategoriaId() == null ? null : categorias.findById(r.getCategoriaId()).map(CategoriaGasto::getNombre).orElse(null);
        String ultimo = r.getId() == null ? null : obligaciones.ultimoPeriodo(r.getId());
        YearMonth proximo = ultimo == null ? YearMonth.from(r.getDesde()) : YearMonth.parse(ultimo).plusMonths(r.getCadaMeses());
        if (r.getHasta() != null && proximo.isAfter(YearMonth.from(r.getHasta()))) proximo = null;
        return new RecurrenteDTO(r.getId(), r.getTerceroId(), t == null ? null : t.getNombre(), r.getCategoriaId(), cat,
                r.getConcepto(), r.getSubtotal(), r.getIva(), r.getRetenciones(),
                r.getSubtotal().add(r.getIva()).subtract(r.getRetenciones()), r.getTipoSoporte(), r.getCadaMeses(),
                r.getDiaMes(), r.getDiasParaPagar(), r.getDesde(), r.getHasta(), r.getRequiereAprobacion(), r.getActiva(),
                ultimo, proximo == null ? null : proximo.toString(),
                r.getId() == null ? List.of() : centros.obtener(com.varcal.cheermanager.Models.Costos.DistribucionCosto.RECURRENTE, r.getId(), null).lineas());
    }
}
