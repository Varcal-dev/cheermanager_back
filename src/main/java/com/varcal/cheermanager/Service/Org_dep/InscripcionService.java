package com.varcal.cheermanager.Service.Org_dep;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.DTO.Financiero.ResumenGeneracionCobrosDTO;
import com.varcal.cheermanager.DTO.Org_dep.DeportistaInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.DeportistaNoInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionDetalleDto;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionActualizacionDTO;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionDto;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionSimpleDTO;
import com.varcal.cheermanager.Models.Financiero.Convenio;
import com.varcal.cheermanager.Models.Financiero.Descuento;
import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Models.Org_dep.Temporada;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.Service.Historiales.HistorialPlanesDeportistaService;
import com.varcal.cheermanager.Utils.CalendarioHabil;
import com.varcal.cheermanager.repository.Financiero.ConvenioRepository;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Financiero.PlanPagoRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;
import com.varcal.cheermanager.repository.Org_dep.TemporadaRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

@Service
public class InscripcionService {

    @Autowired
    private InscripcionRepository inscripcionRepository;

    @Autowired
    private TemporadaRepository temporadaRepository;

    @Autowired
    private DeportistaRepository deportistaRepository;

    @Autowired
    private PlanPagoRepository planPagoRepository;

    @Autowired
    private FacturaRepository facturaRepository;

    @Autowired(required = false)
    private com.varcal.cheermanager.Service.Costos.CostoFacturaService costoFactura;

    @Autowired
    private ConvenioRepository convenioRepository;

    @Autowired
    private PagoRepository pagoRepository;

    @Autowired
    private HistorialPlanesDeportistaService historialPlanesDeportistaService;

    @Autowired
    private FacturaService facturaService;

    @Autowired
    private PlatformTransactionManager txManager;

    public List<Object[]> obtenerDetalleInscripciones() {
        return inscripcionRepository.obtenerVistaInscripcionesDetalle();
    }

    public Inscripcion obtenerPorId(Integer id) {
        return inscripcionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Inscripción no encontrada"));
    }

    // @Transactional: crea la Inscripcion y, a partir de ella, la(s) Factura(s)
    // correspondientes. Si algo falla en el camino, la inscripción tampoco
    // debe quedar guardada — de lo contrario tendríamos deportistas
    // "inscritos" sin nada que cobrarles (o cobrados a medias).
    @Transactional
    public Inscripcion crearInscripcion(InscripcionDto dto) {
        Inscripcion inscripcion = new Inscripcion();

        Deportista deportista = deportistaRepository.findById(dto.getDeportistaId())
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado"));

        PlanPago planInscripcion = planPagoRepository.findById(dto.getPlanPagoId())
                .orElseThrow(() -> new RuntimeException("Plan de pago no encontrado"));

        inscripcion.setDeportista(deportista);
        inscripcion.setPlanPago(planInscripcion);
        inscripcion.setFechaInscripcion(dto.getFechaInscripcion());
        inscripcion.setFechaVencimiento(dto.getFechaVencimiento());
        inscripcion.setEstado(Inscripcion.EstadoInscripcion.valueOf(dto.getEstado()));
        // Temporada: la indicada (renovacion/solicitud) o, por defecto, la activa del club (si hay una).
        if (dto.getTemporadaId() != null) {
            inscripcion.setTemporada(temporadaRepository.findById(dto.getTemporadaId())
                    .orElseThrow(() -> new RuntimeException("Temporada no encontrada")));
        } else {
            temporadaRepository.findFirstByActivaTrue().ifPresent(inscripcion::setTemporada);
        }

        // Plan de mensualidad (opcional). Si se indica, la inscripción queda
        // vinculada a él para que el proceso mensual de facturación (más
        // abajo) sepa que debe generarle cobros recurrentes.
        if (dto.getPlanMensualidadId() != null) {
            PlanPago planMensualidad = planPagoRepository.findById(dto.getPlanMensualidadId())
                    .orElseThrow(() -> new RuntimeException("Plan de mensualidad no encontrado"));
            inscripcion.setPlanMensualidad(planMensualidad);
        }

        Inscripcion guardada = inscripcionRepository.save(inscripcion);

        // Factura #1: cobro único de inscripción (periodo = null, marca que
        // es un cobro de una sola vez, no recurrente).
        generarFacturaParaPlan(guardada, planInscripcion, guardada.getFechaInscripcion(), null, "Inscripción");

        // Factura #2 (si se eligió plan de mensualidad): el primer mes queda
        // facturado desde ya, para no dejarlo sin cobrar hasta que corra el
        // primer proceso mensual.
        if (guardada.getPlanMensualidad() != null) {
            // Si la temporada empieza en un mes POSTERIOR, la primera mensualidad es la de ese mes y se
            // emite su primer dia habil (no se cobran meses anteriores al inicio de la temporada).
            LocalDate fechaMens = guardada.getFechaInscripcion();
            YearMonth periodoMens = YearMonth.from(fechaMens);
            Temporada t = guardada.getTemporada();
            if (t != null && YearMonth.from(t.getFechaInicio()).isAfter(periodoMens)) {
                periodoMens = YearMonth.from(t.getFechaInicio());
                fechaMens = CalendarioHabil.primerDiaHabil(periodoMens);
            }
            generarFacturaParaPlan(guardada, guardada.getPlanMensualidad(), fechaMens,
                    periodoMens.toString(), "Mensualidad");
        }

        return guardada;
    }

    // Construye y guarda una Factura para un plan (de inscripción o de
    // mensualidad) asociado a una inscripción. `periodo` va en null para
    // cobros únicos (inscripción) y en formato "yyyy-MM" para mensualidad.
    private Factura generarFacturaParaPlan(Inscripcion inscripcion, PlanPago plan, LocalDate fechaEmision,
            String periodo, String etiquetaConcepto) {
        Deportista deportista = inscripcion.getDeportista();
        ResultadoCalculoFactura calculo = calcularTotalFactura(plan, deportista, fechaEmision, etiquetaConcepto);

        Factura factura = new Factura();
        factura.setNumeroFactura(generarNumeroFactura());
        factura.setFechaEmision(fechaEmision);
        factura.setPersona(deportista.getPersona());
        factura.setDescripcion(calculo.descripcion);
        factura.setDescuento(calculo.descuentoAplicado);
        factura.setTotal(calculo.total);
        factura.setInscripcion(inscripcion);
        factura.setPeriodo(periodo);
        factura.setConcepto(periodo == null ? "INSCRIPCION" : "MENSUALIDAD");
        factura.setFechaVencimiento(FacturaService.calcularVencimiento(fechaEmision));

        Factura guardada = facturaRepository.save(factura);
        if (costoFactura != null) costoFactura.asignarAlEmitir(guardada);
        return guardada;
    }

    // ===== Facturación mensual de mensualidades =====
    //
    // Recorre todas las inscripciones activas con plan de mensualidad y le
    // genera la factura del período indicado a cada una — salvo que ya
    // tenga una para ese mismo período (así correr esto dos veces en el
    // mismo mes no duplica cobros).
    //
    // Es un proceso disparado manualmente (botón en el frontend), no un cron
    // automático: así el club conserva control y visibilidad de cuándo se
    // generan los cobros, en vez de que ocurra en segundo plano sin que
    // nadie lo vea. Si más adelante se quiere automatizar con @Scheduled,
    // este mismo método es el que se llamaría desde el job.
    @Transactional
    public ResumenGeneracionCobrosDTO generarCobrosMensualidad(String periodo) {
        YearMonth periodoParseado;
        try {
            periodoParseado = YearMonth.parse(periodo);
        } catch (Exception e) {
            throw new RuntimeException("Formato de período inválido. Usa yyyy-MM, ej: 2026-08");
        }

        // Regla de negocio: la mensualidad se emite el PRIMER DIA HABIL del mes (lunes a viernes,
        // sin festivos de Colombia) y vence a los 10 dias.
        LocalDate fechaEmision = CalendarioHabil.primerDiaHabil(periodoParseado);
        String periodoStr = periodoParseado.toString();

        List<Inscripcion> inscripcionesConMensualidad = inscripcionRepository
                .findByEstadoAndPlanMensualidadIsNotNull(Inscripcion.EstadoInscripcion.Activa);

        ResumenGeneracionCobrosDTO resumen = new ResumenGeneracionCobrosDTO();
        resumen.setPeriodo(periodoStr);

        for (Inscripcion inscripcion : inscripcionesConMensualidad) {
            // Inscripciones posteriores al periodo no se cobran hacia atras.
            if (YearMonth.from(inscripcion.getFechaInscripcion()).isAfter(periodoParseado)) {
                continue;
            }
            // La temporada aun no ha empezado en ese mes (inscripcion anticipada a la nueva temporada).
            Temporada tInsc = inscripcion.getTemporada();
            if (tInsc != null && YearMonth.from(tInsc.getFechaInicio()).isAfter(periodoParseado)) {
                continue;
            }
            // La membresia ya vencio (fin de temporada): no se cobran meses posteriores. Si el club
            // renueva, la nueva inscripcion (otra temporada) es la que factura.
            if (inscripcion.getFechaVencimiento() != null
                    && inscripcion.getFechaVencimiento().isBefore(periodoParseado.atDay(1))) {
                continue;
            }

            // Una factura ANULADA de ese periodo tambien cuenta como "ya facturado": si no, el
            // proceso la volveria a crear cada vez que corre.
            boolean yaFacturado = facturaRepository
                    .findByInscripcionIdAndPeriodo(inscripcion.getId(), periodoStr)
                    .isPresent();

            if (yaFacturado) {
                resumen.setYaFacturadas(resumen.getYaFacturadas() + 1);
                continue;
            }

            try {
                if (facturarMensualidadConReintento(inscripcion.getId(), fechaEmision, periodoStr)) {
                    resumen.setFacturasGeneradas(resumen.getFacturasGeneradas() + 1);
                } else {
                    // Otro proceso (el job o el boton manual) la creo entre la consulta y el insert.
                    resumen.setYaFacturadas(resumen.getYaFacturadas() + 1);
                }
            } catch (Exception e) {
                resumen.getErrores().add("Inscripción #" + inscripcion.getId() + ": " + ErrorPublico.de(e));
            }
        }

        return resumen;
    }

    // ===== FIN-01: una mensualidad por inscripcion y periodo, tambien bajo concurrencia =====
    //
    // La regla la impone la BD (UNIQUE club_id + inscripcion_id + periodo, migracion V47); la consulta
    // previa solo evita trabajo. Cada mensualidad se crea en su PROPIA transaccion: una violacion del
    // UNIQUE (otro proceso gano la carrera) marca como rollback-only la transaccion donde ocurre, y si
    // fuera la del lote se perderian todas las facturas del mes. Dentro de la transaccion nueva se vuelve
    // a leer todo (instantanea fresca): asi se ven las facturas que otros ya confirmaron y el consecutivo
    // del numero de factura no se repite.
    //
    // Devuelve true si la creo esta llamada, false si ya existia (la creo otro proceso).
    private boolean facturarMensualidadConReintento(Integer inscripcionId, LocalDate fechaEmision, String periodo) {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        TransactionTemplate soloLectura = new TransactionTemplate(txManager);
        soloLectura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        soloLectura.setReadOnly(true);

        // 2 intentos: el 2.o cubre la colision (muy rara) del consecutivo del numero de factura con otro proceso.
        for (int intento = 1; ; intento++) {
            try {
                Boolean creada = tx.execute(status -> {
                    if (facturaRepository.findByInscripcionIdAndPeriodo(inscripcionId, periodo).isPresent()) {
                        return false;
                    }
                    Inscripcion fresca = inscripcionRepository.findById(inscripcionId)
                            .orElseThrow(() -> new RuntimeException("Inscripción no encontrada"));
                    generarFacturaParaPlan(fresca, fresca.getPlanMensualidad(), fechaEmision, periodo, "Mensualidad");
                    return true;
                });
                return Boolean.TRUE.equals(creada);
            } catch (DataIntegrityViolationException e) {
                Boolean existe = soloLectura.execute(status ->
                        facturaRepository.findByInscripcionIdAndPeriodo(inscripcionId, periodo).isPresent());
                if (Boolean.TRUE.equals(existe)) {
                    return false;
                }
                if (intento >= 2) {
                    throw e;
                }
            }
        }
    }

    // ===== CABO 1: descuento de convenio aplicado automáticamente =====
    //
    // Combina el descuento propio del PlanPago con el descuento del Convenio
    // del deportista (si tiene uno vigente). Se combinan multiplicativamente
    // (no se suman los porcentajes): si el plan ya tiene 10% y el convenio
    // tiene 20%, el resultado NO es 30% de descuento sobre el valor base, sino
    // aplicar primero uno y luego el otro sobre lo que queda. Es la forma
    // correcta de combinar dos descuentos independientes sin que, al sumar
    // porcentajes, dos descuentos grandes terminen regalando más de lo que el
    // club decidió en cada uno por separado.
    //
    // El descuento de convenio solo se aplica si:
    // - el deportista tiene convenioId
    // - el Convenio existe
    // - la fecha de referencia cae dentro de la vigencia del Convenio
    // (fechaInicio/fechaFin, si están definidas)
    // - el Descuento del convenio está activo=true
    // - la fecha de referencia cae dentro de la vigencia del Descuento
    private ResultadoCalculoFactura calcularTotalFactura(PlanPago planPago, Deportista deportista,
            LocalDate fechaReferencia, String etiquetaConcepto) {
        BigDecimal valorBase = planPago.getValorMensual();
        StringBuilder descripcion = new StringBuilder(etiquetaConcepto + " - Plan: " + planPago.getNombre());

        // 1. Descuento propio del plan
        BigDecimal totalConDescuentoPlan = aplicarPorcentaje(valorBase, planPago.getDescuentoPorcentaje());
        if (esDescuentoPositivo(planPago.getDescuentoPorcentaje())) {
            descripcion.append(" (descuento de plan ").append(planPago.getDescuentoPorcentaje()).append("%)");
        }

        // 2. Descuento de convenio del deportista, si tiene uno vigente
        Descuento descuentoConvenioAplicado = null;
        BigDecimal totalFinal = totalConDescuentoPlan;

        Convenio convenio = obtenerConvenioVigente(deportista, fechaReferencia);
        if (convenio != null) {
            Descuento descuento = convenio.getDescuento();
            if (esDescuentoVigente(descuento, fechaReferencia)) {
                totalFinal = aplicarPorcentaje(totalConDescuentoPlan, descuento.getPorcentaje());
                descuentoConvenioAplicado = descuento;
                descripcion.append(" + convenio '").append(convenio.getNombreEmpresa())
                        .append("' (").append(descuento.getPorcentaje()).append("%)");
            }
        }

        totalFinal = totalFinal.setScale(2, RoundingMode.HALF_UP);

        ResultadoCalculoFactura resultado = new ResultadoCalculoFactura();
        resultado.total = totalFinal;
        resultado.descuentoAplicado = descuentoConvenioAplicado;
        resultado.descripcion = descripcion.toString();
        return resultado;
    }

    private Convenio obtenerConvenioVigente(Deportista deportista, LocalDate fechaReferencia) {
        if (deportista.getConvenioId() == null) {
            return null;
        }
        return convenioRepository.findById(deportista.getConvenioId())
                .filter(c -> dentroDeRango(fechaReferencia, c.getFechaInicio(), c.getFechaFin()))
                .orElse(null);
    }

    private boolean esDescuentoVigente(Descuento descuento, LocalDate fechaReferencia) {
        if (descuento == null || !Boolean.TRUE.equals(descuento.getActivo())) {
            return false;
        }
        return dentroDeRango(fechaReferencia, descuento.getFechaInicio(), descuento.getFechaFin());
    }

    // fechaInicio/fechaFin nulas se tratan como "sin límite" en ese extremo.
    private boolean dentroDeRango(LocalDate fecha, LocalDate inicio, LocalDate fin) {
        if (fecha == null) {
            return true;
        }
        boolean despuesDeInicio = (inicio == null) || !fecha.isBefore(inicio);
        boolean antesDeFin = (fin == null) || !fecha.isAfter(fin);
        return despuesDeInicio && antesDeFin;
    }

    private boolean esDescuentoPositivo(BigDecimal porcentaje) {
        return porcentaje != null && porcentaje.compareTo(BigDecimal.ZERO) > 0;
    }

    private BigDecimal aplicarPorcentaje(BigDecimal valor, BigDecimal porcentajeDescuento) {
        if (!esDescuentoPositivo(porcentajeDescuento)) {
            return valor;
        }
        BigDecimal factor = porcentajeDescuento.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        BigDecimal montoDescuento = valor.multiply(factor);
        return valor.subtract(montoDescuento);
    }

    private static class ResultadoCalculoFactura {
        BigDecimal total;
        Descuento descuentoAplicado;
        String descripcion;
    }

    // Genera un número de factura único con formato FAC-{año}-{secuencial}.
    private String generarNumeroFactura() {
        String prefijo = "FAC-" + Year.now().getValue() + "-";
        long siguiente = facturaRepository.countByNumeroFacturaStartingWith(prefijo) + 1;

        String numero;
        do {
            numero = prefijo + String.format("%04d", siguiente);
            siguiente++;
        } while (facturaRepository.findByNumeroFactura(numero).isPresent());

        return numero;
    }

    // ===== CABO 2: si cambia el plan de pago, se recalcula la factura =====
    //
    // @Transactional: lee la inscripción, la factura de inscripción asociada
    // (si existe) y guarda ambas como una sola unidad.
    @Transactional
    public Inscripcion actualizarInscripcion(Integer id, InscripcionActualizacionDTO cambios) {
        Inscripcion existente = obtenerPorId(id);

        boolean cambioPlan = cambios.getPlanPago() != null
                && !cambios.getPlanPago().getId().equals(existente.getPlanPago().getId());

        existente.setFechaInscripcion(cambios.getFechaInscripcion());
        existente.setFechaVencimiento(cambios.getFechaVencimiento());
        existente.setEstado(Inscripcion.EstadoInscripcion.valueOf(cambios.getEstado()));

        if (cambios.getPlanPago() != null) {
            PlanPago plan = planPagoRepository.findById(
                    cambios.getPlanPago().getId())
                    .orElseThrow(() -> new RuntimeException("Plan no encontrado"));
            existente.setPlanPago(plan);
        }

        // Cambio de plan de mensualidad: no requiere recalcular nada
        // retroactivamente (a diferencia del plan de inscripción). Las
        // facturas de mensualidad ya generadas quedan como están; el
        // siguiente cobro mensual que se genere usará el plan nuevo, que es
        // el comportamiento correcto para un cargo recurrente hacia adelante.
        if (cambios.getPlanMensualidad() != null) {
            PlanPago planMensualidad = planPagoRepository.findById(
                    cambios.getPlanMensualidad().getId())
                    .orElseThrow(() -> new RuntimeException("Plan de mensualidad no encontrado"));
            existente.setPlanMensualidad(planMensualidad);
        }

        Inscripcion guardada = inscripcionRepository.save(existente);

        // Si cambió el plan de inscripción, recalculamos el total de esa
        // factura específica (si la tiene) para que no quede desincronizada,
        // y dejamos constancia del cambio en HistorialPlanesDeportista.
        if (cambioPlan) {
            recalcularFacturaDeInscripcion(guardada);
            historialPlanesDeportistaService.registrarCambioDePlan(
                    guardada.getDeportista().getId(),
                    guardada.getPlanPago().getId(),
                    com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy(),
                    "Cambio de plan en inscripción #" + guardada.getId());
        }

        return guardada;
    }

    private void recalcularFacturaDeInscripcion(Inscripcion inscripcion) {
        // Una inscripción puede tener varias facturas (inscripción +
        // mensualidades). La factura de INSCRIPCIÓN es la única con
        // periodo == null — es la que hay que recalcular acá, nunca las de
        // mensualidad.
        facturaRepository.findByInscripcionId(inscripcion.getId()).stream()
                .filter(f -> f.getPeriodo() == null)
                .findFirst()
                .ifPresent(factura -> {

                    // No recalculamos si la factura ya tiene pagos en estado
                    // "Pagado": cambiar el total por debajo de un pago ya
                    // confirmado dejaría el saldo en un estado contradictorio.
                    // En ese caso, el ajuste debe hacerse manualmente.
                    boolean tienePagosConfirmados = pagoRepository.findByFacturaId(factura.getId()).stream()
                            .anyMatch(p -> p.getEstado() == EstadoPago.Pagado);

                    if (tienePagosConfirmados) {
                        throw new RuntimeException(
                                "No se puede cambiar el plan de pago: la factura " + factura.getNumeroFactura()
                                        + " ya tiene pagos registrados. Anula o ajusta los pagos antes de cambiar el plan.");
                    }

                    ResultadoCalculoFactura calculo = calcularTotalFactura(
                            inscripcion.getPlanPago(), inscripcion.getDeportista(), factura.getFechaEmision(),
                            "Inscripción");

                    factura.setDescripcion(calculo.descripcion);
                    factura.setDescuento(calculo.descuentoAplicado);
                    factura.setTotal(calculo.total);
                    facturaRepository.save(factura);
                    if (costoFactura != null) costoFactura.totalCambiado(factura);
                });
    }

    // ===== CABO 3: qué pasa con la(s) factura(s) al eliminar la inscripción =====
    //
    // @Transactional: recorre TODAS las facturas asociadas (inscripción +
    // mensualidades ya generadas) y las borra o desvincula, junto con la
    // inscripción, como una sola unidad.
    // READ_COMMITTED + bloqueo de cada factura antes de mirar sus pagos (igual que PagoService): sin esto, un pago que
    // llega justo despues de la comprobacion (p. ej. el webhook de Wompi) quedaria sobre una factura recien anulada.
    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void eliminarInscripcion(Integer id) {
        if (!inscripcionRepository.existsById(id)) {
            throw new RuntimeException("Inscripción no encontrada con ID: " + id);
        }

        List<Factura> facturas = facturaRepository.findByInscripcionId(id);
        Integer usuarioId = FacturaService.usuarioActualId();
        for (Factura sinBloquear : facturas) {
            Factura factura = facturaRepository.findByIdForUpdate(sinBloquear.getId()).orElse(sinBloquear);
            boolean tienePagos = !pagoRepository.findByFacturaId(factura.getId()).isEmpty();

            if (!tienePagos && !Boolean.TRUE.equals(factura.getAnulada())) {
                // Las facturas no se borran: sin pagos, se ANULA (queda el rastro con motivo).
                facturaService.marcarAnulada(factura, "Inscripción #" + id + " eliminada",
                        usuarioId, java.time.LocalDateTime.now());
            }
            // Con pagos (confirmados o pendientes) se conserva tal cual: el historial financiero
            // no se toca. En ambos casos se desvincula de la inscripción que va a desaparecer.
            factura.setInscripcion(null);
            facturaRepository.save(factura);
        }


        inscripcionRepository.deleteById(id);
    }

    public List<InscripcionSimpleDTO> listarInscripcionesSimples() {
        return inscripcionRepository.findAll().stream().map(ins -> {
            InscripcionSimpleDTO dto = new InscripcionSimpleDTO();
            dto.setId(ins.getId().intValue());
            dto.setDeportista(ins.getDeportista().getPersona().getNombre() + " "
                    + ins.getDeportista().getPersona().getApellidos());
            dto.setFechaInscripcion(ins.getFechaInscripcion());
            dto.setPlanPago(ins.getPlanPago().getTipoPlan().getNombre());
            dto.setEstado(ins.getEstado().name());
            return dto;
        }).collect(Collectors.toList());
    }

    public List<Object[]> obtenerDeportistasNoInscritos() {
        return inscripcionRepository.obtenerVistaDeportistasNoInscritos();
    }

    public List<Object[]> obtenerDeportistasInscritos() {
        return inscripcionRepository.obtenerVistaDeportistasInscritos();
    }

    // Devuelve TODAS las facturas generadas para esta inscripción: la de
    // inscripción (periodo null) y cada mensualidad ya facturada (periodo
    // yyyy-MM). Antes devolvía solo una, porque solo podía existir una.
    public List<Factura> obtenerFacturasDeInscripcion(Integer inscripcionId) {
        if (!inscripcionRepository.existsById(inscripcionId)) {
            throw new RuntimeException("Inscripción no encontrada con ID: " + inscripcionId);
        }
        return facturaRepository.findByInscripcionId(inscripcionId);
    }

    public List<InscripcionDetalleDto> obtenerDetalleInscripcionesDTO() {
        return obtenerDetalleInscripciones().stream()
                .map(this::mapToDetalleDto)
                .collect(Collectors.toList());
    }

    public List<DeportistaNoInscritoDTO> obtenerDeportistasNoInscritosDTO() {
        return obtenerDeportistasNoInscritos().stream()
                .map(this::mapToNoInscritoDto)
                .collect(Collectors.toList());
    }

    public List<DeportistaInscritoDTO> obtenerDeportistasInscritosDTO() {
        return obtenerDeportistasInscritos().stream()
                .map(this::mapToInscritoDto)
                .collect(Collectors.toList());
    }

    // vista_inscripciones_detalle: inscripcion_id, deportista_id, deportista,
    // nivel,
    // fecha_inscripcion, fecha_vencimiento, estado, plan_pago, grupo_asignado,
    // documentos_completos
    private InscripcionDetalleDto mapToDetalleDto(Object[] row) {
        InscripcionDetalleDto dto = new InscripcionDetalleDto();
        dto.setInscripcionId(toLong(row[0]));
        dto.setDeportistaId(toLong(row[1]));
        dto.setDeportista((String) row[2]);
        dto.setNivel((String) row[3]);
        dto.setFechaInscripcion(toLocalDate(row[4]));
        dto.setFechaVencimiento(toLocalDate(row[5]));
        dto.setEstado((String) row[6]);
        dto.setPlanPago((String) row[7]);
        dto.setGrupoAsignado((String) row[8]);
        dto.setDocumentosCompletos(toBoolean(row[9]));
        return dto;
    }

    // vista_deportistas_no_inscritos: deportista_id, nombre_completo, nivel
    private DeportistaNoInscritoDTO mapToNoInscritoDto(Object[] row) {
        DeportistaNoInscritoDTO dto = new DeportistaNoInscritoDTO();
        dto.setDeportistaId(toInteger(row[0]));
        dto.setNombreCompleto((String) row[1]);
        dto.setNivel((String) row[2]);
        return dto;
    }

    // vista_deportistas_inscritos: deportista_id, nombre, apellidos, telefono,
    // fecha_nacimiento, genero, nivel, fecha_inscripcion, fecha_vencimiento,
    // estado_inscripcion, plan_pago, tipo_plan, valor_mensual, estado_deportista,
    // grupo_entrenamiento
    private DeportistaInscritoDTO mapToInscritoDto(Object[] row) {
        DeportistaInscritoDTO dto = new DeportistaInscritoDTO();
        dto.setDeportistaId(toInteger(row[0]));
        dto.setNombre((String) row[1]);
        dto.setApellidos((String) row[2]);
        dto.setTelefono((String) row[3]);
        dto.setFechaNacimiento(toLocalDate(row[4]));
        dto.setGenero((String) row[5]);
        dto.setNivel((String) row[6]);
        dto.setFechaInscripcion(toLocalDate(row[7]));
        dto.setFechaVencimiento(toLocalDate(row[8]));
        dto.setEstadoInscripcion((String) row[9]);
        dto.setPlanPago((String) row[10]);
        dto.setTipoPlan((String) row[11]);
        dto.setValorMensual(toBigDecimal(row[12]));
        dto.setEstadoDeportista((String) row[13]);
        dto.setGrupoEntrenamiento((String) row[14]);
        return dto;
    }

    private Integer toInteger(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private Long toLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null)
            return null;
        if (value instanceof BigDecimal)
            return (BigDecimal) value;
        return new BigDecimal(value.toString());
    }

    private LocalDate toLocalDate(Object value) {
        if (value == null)
            return null;
        if (value instanceof LocalDate)
            return (LocalDate) value;
        if (value instanceof java.sql.Date)
            return ((java.sql.Date) value).toLocalDate();
        return LocalDate.parse(value.toString());
    }

    private Boolean toBoolean(Object value) {
        if (value == null)
            return null;
        if (value instanceof Boolean)
            return (Boolean) value;
        if (value instanceof Number)
            return ((Number) value).intValue() != 0;
        return Boolean.parseBoolean(value.toString());
    }
}