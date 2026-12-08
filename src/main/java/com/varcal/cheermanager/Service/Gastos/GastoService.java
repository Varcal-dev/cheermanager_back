package com.varcal.cheermanager.Service.Gastos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.PagoAplicacion;
import com.varcal.cheermanager.Models.Gastos.PagoTercero;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Gastos.PagoAplicacionRepository;
import com.varcal.cheermanager.repository.Gastos.PagoTerceroRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;

/**
 * Gastos y cuentas por pagar (F1 1.4). Una obligacion es un gasto con un tercero; su saldo y estado se CALCULAN con las
 * aplicaciones de pago. Un pago saca dinero de una cuenta (un solo movimiento de tesoreria, en la misma transaccion) y se
 * aplica a una o varias obligaciones del mismo tercero; lo que sobra queda como saldo a favor (anticipo) aplicable luego.
 * Los pagos simultaneos sobre la misma obligacion se serializan con bloqueo pesimista: nunca se paga mas que el saldo.
 * Nada se borra: se anula con motivo y usuario.
 */
@Service
// READ_COMMITTED en las operaciones que bloquean una obligacion o un pago y luego leen saldos: MySQL (REPEATABLE READ) mostraria
// la vista anterior al bloqueo y dos pagos simultaneos podrian sumar mas que el gasto. Igual que PagoService y VentaService.
public class GastoService {

    public record PagarAhora(Integer cuentaId, LocalDate fecha, String referencia) {
    }

    public record ObligacionRequest(Integer terceroId, Integer categoriaId, String concepto, LocalDate fechaEmision,
                                    LocalDate fechaVencimiento, BigDecimal subtotal, BigDecimal iva,
                                    BigDecimal retenciones, String tipoSoporte, String numeroSoporte, String cufe,
                                    PagarAhora pagarAhora,
                                    List<com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaRequest> reparto) {
        /** Sin reparto: el gasto queda «sin asignar». */
        public ObligacionRequest(Integer terceroId, Integer categoriaId, String concepto, LocalDate fechaEmision,
                                 LocalDate fechaVencimiento, BigDecimal subtotal, BigDecimal iva, BigDecimal retenciones,
                                 String tipoSoporte, String numeroSoporte, String cufe, PagarAhora pagarAhora) {
            this(terceroId, categoriaId, concepto, fechaEmision, fechaVencimiento, subtotal, iva, retenciones, tipoSoporte,
                    numeroSoporte, cufe, pagarAhora, null);
        }
    }

    public record AplicacionRequest(Integer obligacionId, BigDecimal monto) {
    }

    public record PagoRequest(Integer terceroId, Integer cuentaId, LocalDate fecha, BigDecimal monto, String referencia,
                              List<AplicacionRequest> aplicaciones) {
    }

    public record ObligacionDTO(Integer id, Integer terceroId, String terceroNombre, Integer categoriaId,
                                String categoriaNombre, String concepto, LocalDate fechaEmision,
                                LocalDate fechaVencimiento, BigDecimal subtotal, BigDecimal iva, BigDecimal retenciones,
                                BigDecimal total, String tipoSoporte, String numeroSoporte, String cufe,
                                BigDecimal pagado, BigDecimal saldo, String estado, String advertencia, Boolean anulada,
                                String motivoAnulacion, Integer recurrenteId, String periodo, String estadoAprobacion) {
    }

    public record PagoDTO(Integer id, Integer terceroId, String terceroNombre, Integer cuentaId, String tipo,
                          LocalDate fecha, BigDecimal monto, BigDecimal aplicado, BigDecimal disponible,
                          String referencia, Boolean anulado, String motivoAnulacion) {
    }

    public record Resultado(ObligacionDTO obligacion, PagoDTO pago, String aviso) {
    }

    public record SaldoTerceroDTO(Integer terceroId, BigDecimal porPagar, BigDecimal saldoAFavor) {
    }

    private final ObligacionRepository obligaciones;
    private final PagoTerceroRepository pagos;
    private final PagoAplicacionRepository aplicaciones;
    private final TerceroRepository terceros;
    private final CategoriaGastoRepository categorias;
    private final TesoreriaService tesoreria;

    private final com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService periodos;
    private final com.varcal.cheermanager.Service.Costos.CentroCostoService centros;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.varcal.cheermanager.repository.Personas.HoraEntrenadorRepository horasPersonal;

    public GastoService(ObligacionRepository obligaciones, PagoTerceroRepository pagos,
                        PagoAplicacionRepository aplicaciones, TerceroRepository terceros,
                        CategoriaGastoRepository categorias, TesoreriaService tesoreria,
                        com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService periodos,
                        com.varcal.cheermanager.Service.Costos.CentroCostoService centros) {
        this.periodos = periodos;
        this.centros = centros;
        this.obligaciones = obligaciones;
        this.pagos = pagos;
        this.aplicaciones = aplicaciones;
        this.terceros = terceros;
        this.categorias = categorias;
        this.tesoreria = tesoreria;
    }

    // ---------------- Obligaciones ----------------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Resultado crear(ObligacionRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del gasto");
        Tercero tercero = terceroActivo(req.terceroId());
        Obligacion o = new Obligacion();
        o.setTerceroId(tercero.getId());
        if (req.categoriaId() != null) {
            CategoriaGasto c = categorias.findById(req.categoriaId())
                    .orElseThrow(() -> new IllegalArgumentException("La categoría no existe en este club"));
            if (!Boolean.TRUE.equals(c.getActiva())) throw new IllegalArgumentException("La categoría «" + c.getNombre() + "» está inactiva");
            o.setCategoriaId(c.getId());
        }
        String concepto = req.concepto() == null ? "" : req.concepto().trim();
        if (concepto.length() < 3 || concepto.length() > 200) {
            throw new IllegalArgumentException("El concepto es obligatorio (entre 3 y 200 caracteres)");
        }
        o.setConcepto(concepto);
        if (req.fechaEmision() == null || req.fechaVencimiento() == null) {
            throw new IllegalArgumentException("Indica la fecha de emisión y la de vencimiento");
        }
        if (req.fechaEmision().isAfter(SuscripcionService.hoy())) throw new IllegalArgumentException("La fecha de emisión no puede ser futura");
        if (req.fechaVencimiento().isBefore(req.fechaEmision())) {
            throw new IllegalArgumentException("El vencimiento no puede ser anterior a la emisión");
        }
        periodos.exigirAbierto(req.fechaEmision());
        o.setFechaEmision(req.fechaEmision());
        o.setFechaVencimiento(req.fechaVencimiento());
        BigDecimal total = aplicarMontos(o, req.subtotal(), req.iva(), req.retenciones());
        String tipo = req.tipoSoporte() == null ? "" : req.tipoSoporte().trim().toUpperCase();
        if (!Obligacion.TIPOS_SOPORTE.contains(tipo)) throw new IllegalArgumentException("Tipo de soporte no válido");
        String numero = vacioANulo(req.numeroSoporte());
        String cufe = vacioANulo(req.cufe());
        if (numero != null && numero.length() > 60) throw new IllegalArgumentException("El número del soporte admite máximo 60 caracteres");
        if (Obligacion.FACTURA_ELECTRONICA.equals(tipo)) {
            if (numero == null) throw new IllegalArgumentException("La factura electrónica requiere el número de la factura");
            if (cufe == null || cufe.length() < 20 || cufe.length() > 100) {
                throw new IllegalArgumentException("La factura electrónica requiere el CUFE (entre 20 y 100 caracteres)");
            }
        } else {
            cufe = null;
        }
        if (Obligacion.SIN_SOPORTE.equals(tipo)) numero = null;
        o.setTipoSoporte(tipo);
        o.setNumeroSoporte(numero);
        o.setCufe(cufe);
        o.setCreadoPor(FacturaService.usuarioActualId());
        o.setCreadoEn(LocalDateTime.now());
        o = obligaciones.save(o);
        if (req.reparto() != null && !req.reparto().isEmpty()) {
            centros.reemplazar(com.varcal.cheermanager.Models.Costos.DistribucionCosto.OBLIGACION, o.getId(), total, req.reparto());
        }

        PagoTercero pago = null;
        String aviso = null;
        if (req.pagarAhora() != null) {
            PagarAhora pa = req.pagarAhora();
            PagoRequest pr = new PagoRequest(tercero.getId(), pa.cuentaId(), pa.fecha(), total, pa.referencia(),
                    List.of(new AplicacionRequest(o.getId(), total)));
            Pagado r = pagarInterno(pr);
            pago = r.pago();
            aviso = r.aviso();
        }
        return new Resultado(aDto(o, new Caches()), pago == null ? null : aDto(pago, new Caches()), aviso);
    }

    @Transactional(readOnly = true)
    public PaginaDTO<ObligacionDTO> listar(String q, String estado, Integer terceroId, int pagina, int tamano) {
        String e = estado == null ? "" : estado.trim().toUpperCase();
        if (!e.isEmpty() && !List.of("PENDIENTE", "PARCIAL", "PAGADA", "VENCIDA", "ANULADA", "POR_APROBAR").contains(e)) {
            throw new IllegalArgumentException("Estado no válido");
        }
        String texto = q == null ? "" : q.trim().toLowerCase();
        int size = Math.min(Math.max(tamano, 1), 100);
        var page = obligaciones.buscar(terceroId == null ? 0 : terceroId, texto, e, SuscripcionService.hoy(),
                PageRequest.of(Math.max(pagina, 0), size));
        Map<Integer, BigDecimal> aplicado = new HashMap<>();
        if (!page.getContent().isEmpty()) {
            for (Object[] fila : aplicaciones.aplicadoPorObligacion(page.getContent().stream().map(Obligacion::getId).toList())) {
                aplicado.put((Integer) fila[0], (BigDecimal) fila[1]);
            }
        }
        Caches c = new Caches();
        return PaginaDTO.de(page, lista -> lista.stream()
                .map(o -> aDto(o, aplicado.getOrDefault(o.getId(), BigDecimal.ZERO), c)).toList());
    }

    @Transactional(readOnly = true)
    public ObligacionDTO obtener(Integer id) {
        return aDto(buscarObligacion(id), new Caches());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ObligacionDTO anular(Integer id, String motivo) {
        String m = FacturaService.validarMotivo(motivo);
        Obligacion o = obligaciones.findByIdForUpdate(id == null ? -1 : id)
                .orElseThrow(() -> new IllegalArgumentException("Gasto no encontrado"));
        if (Boolean.TRUE.equals(o.getAnulada())) throw new IllegalArgumentException("El gasto ya está anulado");
        periodos.exigirAbierto(o.getFechaEmision());
        if (aplicaciones.aplicadoAObligacion(o.getId()).signum() > 0) {
            throw new IllegalArgumentException("El gasto tiene pagos aplicados: anula primero esos pagos");
        }
        o.setAnulada(Boolean.TRUE);
        o.setMotivoAnulacion(m);
        o.setAnuladaPor(FacturaService.usuarioActualId());
        o.setAnuladaEn(LocalDateTime.now());
        // F3 3.2: si el gasto pagaba horas del personal, esas horas quedan libres para liquidarse de nuevo.
        if (horasPersonal != null) horasPersonal.liberarDeObligacion(o.getId());
        return aDto(obligaciones.save(o), new Caches());
    }

    // ---------------- Reparto por centros de costo (F2 2.1) ----------------

    @Transactional(readOnly = true)
    public com.varcal.cheermanager.Service.Costos.CentroCostoService.Reparto reparto(Integer id) {
        Obligacion o = buscarObligacion(id);
        return centros.obtener(com.varcal.cheermanager.Models.Costos.DistribucionCosto.OBLIGACION, o.getId(), o.getTotal());
    }

    /** Cambia el reparto (sin lineas = sin asignar). Un gasto anulado o de un mes entregado no se reparte de nuevo. */
    @Transactional
    public com.varcal.cheermanager.Service.Costos.CentroCostoService.Reparto repartir(
            Integer id, List<com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaRequest> lineas) {
        Obligacion o = obligaciones.findByIdForUpdate(id == null ? -1 : id)
                .orElseThrow(() -> new IllegalArgumentException("Gasto no encontrado"));
        if (Boolean.TRUE.equals(o.getAnulada())) throw new IllegalArgumentException("El gasto está anulado: no se puede repartir");
        periodos.exigirAbierto(o.getFechaEmision());
        return centros.reemplazar(com.varcal.cheermanager.Models.Costos.DistribucionCosto.OBLIGACION, o.getId(), o.getTotal(), lineas);
    }

    // ---------------- Aprobacion (F1 1.5) ----------------

    /** Quien aprueba puede corregir los valores mientras el gasto esta pendiente; aprobado, el valor queda fijo. */
    public record Ajuste(BigDecimal subtotal, BigDecimal iva, BigDecimal retenciones) {
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ObligacionDTO aprobar(Integer id, Ajuste ajuste) {
        Obligacion o = obligaciones.findByIdForUpdate(id == null ? -1 : id)
                .orElseThrow(() -> new IllegalArgumentException("Gasto no encontrado"));
        if (Boolean.TRUE.equals(o.getAnulada()) || !Obligacion.PENDIENTE.equals(o.getEstadoAprobacion())) {
            throw new IllegalArgumentException("El gasto no está pendiente de aprobación");
        }
        periodos.exigirAbierto(o.getFechaEmision());
        if (ajuste != null && ajuste.subtotal() != null) {
            aplicarMontos(o, ajuste.subtotal(), ajuste.iva(), ajuste.retenciones());
            centros.reescalar(o.getId(), o.getTotal());
        }
        o.setEstadoAprobacion(Obligacion.APROBADA);
        o.setAprobadoPor(FacturaService.usuarioActualId());
        o.setAprobadoEn(LocalDateTime.now());
        return aDto(obligaciones.save(o), new Caches());
    }

    /** Rechazar deja el gasto anulado con su motivo; el periodo no se vuelve a generar. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ObligacionDTO rechazar(Integer id, String motivo) {
        String m = FacturaService.validarMotivo(motivo);
        Obligacion o = obligaciones.findByIdForUpdate(id == null ? -1 : id)
                .orElseThrow(() -> new IllegalArgumentException("Gasto no encontrado"));
        if (Boolean.TRUE.equals(o.getAnulada()) || !Obligacion.PENDIENTE.equals(o.getEstadoAprobacion())) {
            throw new IllegalArgumentException("El gasto no está pendiente de aprobación");
        }
        periodos.exigirAbierto(o.getFechaEmision());
        o.setEstadoAprobacion(Obligacion.RECHAZADA);
        o.setAnulada(Boolean.TRUE);
        o.setMotivoAnulacion(m);
        o.setAnuladaPor(FacturaService.usuarioActualId());
        o.setAnuladaEn(LocalDateTime.now());
        // F3 3.2: si el gasto pagaba horas del personal, esas horas quedan libres para liquidarse de nuevo.
        if (horasPersonal != null) horasPersonal.liberarDeObligacion(o.getId());
        return aDto(obligaciones.save(o), new Caches());
    }

    // ---------------- Pagos y anticipos ----------------

    public record Pagado(PagoTercero pago, String aviso) {
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Resultado pagar(PagoRequest req) {
        Pagado r = pagarInterno(req);
        return new Resultado(null, aDto(r.pago(), new Caches()), r.aviso());
    }

    private Pagado pagarInterno(PagoRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del pago");
        // Se puede pagar lo que ya se debe aunque el tercero se haya desactivado despues.
        Tercero tercero = terceros.findById(req.terceroId() == null ? -1 : req.terceroId())
                .orElseThrow(() -> new IllegalArgumentException("El tercero no existe en este club"));
        BigDecimal monto = dinero(req.monto(), "El monto");
        if (monto.signum() <= 0) throw new IllegalArgumentException("El monto debe ser mayor a cero");
        List<AplicacionRequest> aps = req.aplicaciones() == null ? List.of() : req.aplicaciones();
        BigDecimal suma = BigDecimal.ZERO;
        for (AplicacionRequest a : aps) suma = suma.add(a == null || a.monto() == null ? BigDecimal.ZERO : a.monto());
        if (suma.compareTo(monto) > 0) throw new IllegalArgumentException("Lo aplicado a los gastos supera el monto del pago");

        PagoTercero p = new PagoTercero();
        p.setTerceroId(tercero.getId());
        p.setCuentaId(req.cuentaId());
        p.setTipo(aps.isEmpty() ? PagoTercero.ANTICIPO : PagoTercero.PAGO);
        periodos.exigirAbierto(req.fecha());
        p.setFecha(req.fecha());
        p.setMonto(monto);
        p.setReferencia(req.referencia() == null || req.referencia().isBlank() ? null : req.referencia().trim());
        p.setCreadoPor(FacturaService.usuarioActualId());
        p.setCreadoEn(LocalDateTime.now());
        p = pagos.save(p);

        List<Obligacion> aplicadas = aplicarBloqueado(p, aps, monto);

        Integer categoria = null;
        if (!aplicadas.isEmpty() && aplicadas.stream().map(Obligacion::getCategoriaId).distinct().count() == 1) {
            categoria = aplicadas.get(0).getCategoriaId();
        }
        String concepto = aps.isEmpty() ? "Anticipo a " + tercero.getNombre()
                : "Pago a " + tercero.getNombre() + ": " + String.join("; ", aplicadas.stream().map(Obligacion::getConcepto).toList());
        TesoreriaService.EgresoDePago e = tesoreria.registrarEgresoDePago(req.cuentaId(), monto, req.fecha(),
                concepto.length() > 200 ? concepto.substring(0, 200) : concepto, p.getId(), p.getReferencia(),
                tercero.getId(), categoria);
        p.setMovimientoId(e.movimiento().getId());
        p = pagos.save(p);
        return new Pagado(p, e.aviso());
    }

    /**
     * Aplica saldo a favor (anticipo o resto de un pago) a gastos del mismo tercero.
     * Decision (auditoria 2026-12-06, P2-B): NO exige mes abierto. Igual que pagar un gasto de un mes ya entregado con un
     * pago de este mes, aplicar es una operacion de hoy: no cambia el devengo ni el libro de ese mes. Si el contador
     * necesita congelar tambien los saldos, hay que decidirlo para pagar y aplicar a la vez.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Resultado aplicar(Integer pagoId, List<AplicacionRequest> aps) {
        PagoTercero p = pagos.findByIdForUpdate(pagoId == null ? -1 : pagoId)
                .orElseThrow(() -> new IllegalArgumentException("Pago no encontrado"));
        if (Boolean.TRUE.equals(p.getAnulado())) throw new IllegalArgumentException("El pago está anulado");
        if (aps == null || aps.isEmpty()) throw new IllegalArgumentException("Elige a qué gastos aplicar el saldo");
        BigDecimal disponible = p.getMonto().subtract(aplicaciones.aplicadoDePago(p.getId()));
        aplicarBloqueado(p, aps, disponible);
        return new Resultado(null, aDto(p, new Caches()), null);
    }

    /**
     * Valida y guarda aplicaciones. Bloquea cada obligacion (en orden de id, para no abrazarse con otro pago) antes de
     * leer su saldo: dos pagos simultaneos no pueden exceder el saldo.
     */
    private List<Obligacion> aplicarBloqueado(PagoTercero pago, List<AplicacionRequest> aps, BigDecimal disponible) {
        Map<Integer, BigDecimal> porObligacion = new TreeMap<>();
        BigDecimal suma = BigDecimal.ZERO;
        for (AplicacionRequest a : aps) {
            if (a == null || a.obligacionId() == null) throw new IllegalArgumentException("Falta el gasto al que se aplica el pago");
            BigDecimal valor = dinero(a.monto(), "El valor aplicado");
            if (valor.signum() <= 0) throw new IllegalArgumentException("El valor aplicado debe ser mayor a cero");
            if (porObligacion.put(a.obligacionId(), valor) != null) throw new IllegalArgumentException("Un mismo gasto aparece dos veces");
            suma = suma.add(valor);
        }
        if (suma.compareTo(disponible) > 0) throw new IllegalArgumentException("Lo aplicado supera el dinero disponible del pago");
        List<Obligacion> aplicadas = new ArrayList<>();
        for (Map.Entry<Integer, BigDecimal> en : porObligacion.entrySet()) {
            Obligacion o = obligaciones.findByIdForUpdate(en.getKey())
                    .orElseThrow(() -> new IllegalArgumentException("El gasto no existe en este club"));
            if (Boolean.TRUE.equals(o.getAnulada())) throw new IllegalArgumentException("El gasto «" + o.getConcepto() + "» está anulado");
            if (!Obligacion.APROBADA.equals(o.getEstadoAprobacion())) {
                throw new IllegalArgumentException("El gasto «" + o.getConcepto() + "» está pendiente de aprobación");
            }
            if (!o.getTerceroId().equals(pago.getTerceroId())) {
                throw new IllegalArgumentException("El gasto «" + o.getConcepto() + "» es de otro tercero");
            }
            BigDecimal saldo = o.getTotal().subtract(aplicaciones.aplicadoAObligacion(o.getId()));
            if (en.getValue().compareTo(saldo) > 0) {
                throw new IllegalArgumentException("No se puede pagar más que el saldo de «" + o.getConcepto() + "» (saldo "
                        + saldo.toPlainString() + ")");
            }
            PagoAplicacion ap = new PagoAplicacion();
            ap.setPagoId(pago.getId());
            ap.setObligacionId(o.getId());
            ap.setMonto(en.getValue());
            ap.setCreadoEn(LocalDateTime.now());
            aplicaciones.save(ap);
            aplicadas.add(o);
        }
        return aplicadas;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PagoDTO anularPago(Integer id, String motivo) {
        String m = FacturaService.validarMotivo(motivo);
        PagoTercero p = pagos.findByIdForUpdate(id == null ? -1 : id)
                .orElseThrow(() -> new IllegalArgumentException("Pago no encontrado"));
        if (Boolean.TRUE.equals(p.getAnulado())) throw new IllegalArgumentException("El pago ya está anulado");
        periodos.exigirAbierto(p.getFecha());
        if (p.getMovimientoId() != null) tesoreria.anularMovimientoDePago(p.getMovimientoId(), m);
        for (PagoAplicacion a : aplicaciones.findByPagoId(p.getId())) {
            if (!Boolean.TRUE.equals(a.getAnulada())) {
                a.setAnulada(Boolean.TRUE);
                aplicaciones.save(a);
            }
        }
        p.setAnulado(Boolean.TRUE);
        p.setMotivoAnulacion(m);
        p.setAnuladoPor(FacturaService.usuarioActualId());
        p.setAnuladoEn(LocalDateTime.now());
        return aDto(pagos.save(p), new Caches());
    }

    @Transactional(readOnly = true)
    public List<PagoDTO> listarPagos(Integer terceroId) {
        Caches c = new Caches();
        return pagos.findByTerceroIdOrderByFechaDescIdDesc(terceroId).stream().map(p -> aDto(p, c)).toList();
    }

    @Transactional(readOnly = true)
    public SaldoTerceroDTO saldoTercero(Integer terceroId) {
        terceros.findById(terceroId == null ? -1 : terceroId).orElseThrow(() -> new IllegalArgumentException("Tercero no encontrado"));
        BigDecimal porPagar = BigDecimal.ZERO;
        for (Obligacion o : obligaciones.vigentesDeTercero(terceroId)) {
            porPagar = porPagar.add(o.getTotal().subtract(aplicaciones.aplicadoAObligacion(o.getId())));
        }
        BigDecimal favor = BigDecimal.ZERO;
        for (PagoTercero p : pagos.findByTerceroIdAndAnuladoFalse(terceroId)) {
            favor = favor.add(p.getMonto().subtract(aplicaciones.aplicadoDePago(p.getId())));
        }
        return new SaldoTerceroDTO(terceroId, porPagar, favor);
    }

    // ---------------- Auxiliares ----------------

    private Obligacion buscarObligacion(Integer id) {
        return obligaciones.findById(id == null ? -1 : id).orElseThrow(() -> new IllegalArgumentException("Gasto no encontrado"));
    }

    private Tercero terceroActivo(Integer id) {
        if (id == null) throw new IllegalArgumentException("Elige el tercero");
        Tercero t = terceros.findById(id).orElseThrow(() -> new IllegalArgumentException("El tercero no existe en este club"));
        if (!Boolean.TRUE.equals(t.getActivo())) throw new IllegalArgumentException("El tercero «" + t.getNombre() + "» está inactivo");
        return t;
    }

    /** Valida y fija subtotal, IVA, retenciones y el total (subtotal + IVA - retenciones) de una obligacion. */
    static BigDecimal aplicarMontos(Obligacion o, BigDecimal sub, BigDecimal iva, BigDecimal retenciones) {
        BigDecimal subtotal = dinero(sub, "El subtotal");
        BigDecimal i = iva == null ? BigDecimal.ZERO : dinero(iva, "El IVA");
        BigDecimal ret = retenciones == null ? BigDecimal.ZERO : dinero(retenciones, "Las retenciones");
        BigDecimal total = subtotal.add(i).subtract(ret);
        if (subtotal.signum() <= 0 || total.signum() <= 0) {
            throw new IllegalArgumentException("El subtotal debe ser mayor a cero y las retenciones no pueden dejar el total en cero o negativo");
        }
        o.setSubtotal(subtotal);
        o.setIva(i);
        o.setRetenciones(ret);
        o.setTotal(total);
        return total;
    }

    private static BigDecimal dinero(BigDecimal v, String etiqueta) {
        if (v == null || v.signum() < 0 || v.scale() > 2 || v.precision() - v.scale() > 12) {
            throw new IllegalArgumentException(etiqueta + " debe ser un valor positivo con máximo 2 decimales");
        }
        return v;
    }

    private static String vacioANulo(String s) {
        String t = s == null ? "" : s.trim();
        return t.isEmpty() ? null : t;
    }

    static String estado(Obligacion o, BigDecimal pagado, LocalDate hoy) {
        if (Boolean.TRUE.equals(o.getAnulada())) return Obligacion.RECHAZADA.equals(o.getEstadoAprobacion()) ? "RECHAZADA" : "ANULADA";
        if (Obligacion.PENDIENTE.equals(o.getEstadoAprobacion())) return "POR_APROBAR";
        if (pagado.compareTo(o.getTotal()) >= 0) return "PAGADA";
        if (o.getFechaVencimiento().isBefore(hoy)) return "VENCIDA";
        return pagado.signum() > 0 ? "PARCIAL" : "PENDIENTE";
    }

    private static final class Caches {
        final Map<Integer, Tercero> terceros = new HashMap<>();
        final Map<Integer, String> categorias = new HashMap<>();
    }

    private String nombreTercero(Integer id, Caches c) {
        Tercero t = c.terceros.computeIfAbsent(id, k -> terceros.findById(k).orElse(null));
        return t == null ? null : t.getNombre();
    }

    private ObligacionDTO aDto(Obligacion o, Caches c) {
        return aDto(o, aplicaciones.aplicadoAObligacion(o.getId()), c);
    }

    private ObligacionDTO aDto(Obligacion o, BigDecimal pagado, Caches c) {
        Tercero t = c.terceros.computeIfAbsent(o.getTerceroId(), k -> terceros.findById(k).orElse(null));
        String cat = o.getCategoriaId() == null ? null : c.categorias.computeIfAbsent(o.getCategoriaId(),
                k -> categorias.findById(k).map(CategoriaGasto::getNombre).orElse(null));
        boolean anulada = Boolean.TRUE.equals(o.getAnulada());
        BigDecimal saldo = anulada ? BigDecimal.ZERO : o.getTotal().subtract(pagado);
        String advertencia = t != null && !Boolean.TRUE.equals(t.getFactura()) && !Obligacion.DOCUMENTO_SOPORTE.equals(o.getTipoSoporte())
                && !Obligacion.SIN_SOPORTE.equals(o.getTipoSoporte())
                ? "Compra a quien no está obligado a facturar: requiere documento soporte" : null;
        if (Obligacion.SIN_SOPORTE.equals(o.getTipoSoporte())) advertencia = "Gasto sin soporte";
        return new ObligacionDTO(o.getId(), o.getTerceroId(), t == null ? null : t.getNombre(), o.getCategoriaId(), cat,
                o.getConcepto(), o.getFechaEmision(), o.getFechaVencimiento(), o.getSubtotal(), o.getIva(),
                o.getRetenciones(), o.getTotal(), o.getTipoSoporte(), o.getNumeroSoporte(), o.getCufe(), pagado, saldo,
                estado(o, pagado, SuscripcionService.hoy()), advertencia, anulada, o.getMotivoAnulacion(),
                o.getRecurrenteId(), o.getPeriodo(), o.getEstadoAprobacion());
    }

    private PagoDTO aDto(PagoTercero p, Caches c) {
        BigDecimal aplicado = aplicaciones.aplicadoDePago(p.getId());
        boolean anulado = Boolean.TRUE.equals(p.getAnulado());
        return new PagoDTO(p.getId(), p.getTerceroId(), nombreTercero(p.getTerceroId(), c), p.getCuentaId(), p.getTipo(),
                p.getFecha(), p.getMonto(), aplicado, anulado ? BigDecimal.ZERO : p.getMonto().subtract(aplicado),
                p.getReferencia(), anulado, p.getMotivoAnulacion());
    }
}
