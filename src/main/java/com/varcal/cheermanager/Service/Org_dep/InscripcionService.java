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
    private PagoRepository pagoRepository;

    @Autowired
    private HistorialPlanesDeportistaService historialPlanesDeportistaService;

    @Autowired
    private FacturaService facturaService;

    @Autowired
    private FacturaInscripcionService facturaInscripcion;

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
        if (deportista.getEstado() != null && "Retirado".equalsIgnoreCase(deportista.getEstado().getEstado())) {
            throw new RuntimeException("El deportista esta retirado del club: reactivalo antes de inscribirlo");
        }

        PlanPago planInscripcion = planPagoRepository.findById(dto.getPlanPagoId())
                .orElseThrow(() -> new RuntimeException("Plan de pago no encontrado"));

        Inscripcion.EstadoInscripcion estado;
        try {
            estado = Inscripcion.EstadoInscripcion.valueOf(dto.getEstado());
        } catch (IllegalArgumentException e) {
            throw new RuntimeException("Estado de inscripcion invalido: " + dto.getEstado());
        }
        if (dto.getFechaVencimiento() != null && dto.getFechaVencimiento().isBefore(dto.getFechaInscripcion())) {
            throw new RuntimeException("La fecha de vencimiento no puede ser anterior a la fecha de inscripcion");
        }
        // Un plan desactivado o fuera de su vigencia no se puede asignar a una inscripcion nueva.
        exigirPlanVigente(planInscripcion, dto.getFechaInscripcion());

        inscripcion.setDeportista(deportista);
        inscripcion.setPlanPago(planInscripcion);
        inscripcion.setFechaInscripcion(dto.getFechaInscripcion());
        inscripcion.setFechaVencimiento(dto.getFechaVencimiento());
        inscripcion.setEstado(estado);
        // Temporada: la indicada (renovacion/solicitud) o, por defecto, la activa del club (si hay una).
        if (dto.getTemporadaId() != null) {
            inscripcion.setTemporada(temporadaRepository.findById(dto.getTemporadaId())
                    .orElseThrow(() -> new RuntimeException("Temporada no encontrada")));
        } else {
            temporadaRepository.findFirstByActivaTrue().ifPresent(inscripcion::setTemporada);
        }
        Temporada temporada = inscripcion.getTemporada();
        if (temporada != null) {
            if (temporada.getFechaFin() != null && temporada.getFechaFin().isBefore(LocalDate.now())) {
                throw new RuntimeException("La temporada \"" + temporada.getNombre() + "\" ya termino: elige una vigente");
            }
            // La inscripcion vence sola al cerrar la temporada, salvo que se indique otra fecha.
            if (inscripcion.getFechaVencimiento() == null && temporada.getFechaFin() != null) {
                inscripcion.setFechaVencimiento(temporada.getFechaFin());
            }
        }
        // Una sola inscripcion activa por deportista y temporada (renovar en la temporada siguiente, antes de que cierre
        // la actual, si esta permitido: es otra temporada).
        if (estado == Inscripcion.EstadoInscripcion.Activa) {
            Integer temporadaId = temporada != null ? temporada.getId() : null;
            boolean yaTiene = inscripcionRepository
                    .findByDeportistaIdAndEstado(deportista.getId(), Inscripcion.EstadoInscripcion.Activa).stream()
                    .filter(i -> i.vigenteEn(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()))
                    .anyMatch(i -> java.util.Objects.equals(i.getTemporada() != null ? i.getTemporada().getId() : null, temporadaId));
            if (yaTiene) {
                throw new RuntimeException("El deportista ya tiene una inscripcion activa en esta temporada");
            }
        }

        // Plan de mensualidad (opcional). Si se indica, la inscripción queda
        // vinculada a él para que el proceso mensual de facturación (más
        // abajo) sepa que debe generarle cobros recurrentes.
        if (dto.getPlanMensualidadId() != null) {
            PlanPago planMensualidad = planPagoRepository.findById(dto.getPlanMensualidadId())
                    .orElseThrow(() -> new RuntimeException("Plan de mensualidad no encontrado"));
            exigirPlanVigente(planMensualidad, dto.getFechaInscripcion());
            inscripcion.setPlanMensualidad(planMensualidad);
        }

        Inscripcion guardada = inscripcionRepository.save(inscripcion);

        // Factura #1: cobro único de inscripción (periodo = null, marca que
        // es un cobro de una sola vez, no recurrente).
        facturaInscripcion.generarFacturaParaPlan(guardada, planInscripcion, guardada.getFechaInscripcion(), null, "Inscripción");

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
            facturaInscripcion.generarFacturaParaPlan(guardada, guardada.getPlanMensualidad(), fechaMens,
                    periodoMens.toString(), "Mensualidad");
        }

        return guardada;
    }

    private static void exigirPlanVigente(PlanPago plan, LocalDate fecha) {
        if (!plan.vigenteEn(fecha)) {
            throw new RuntimeException("El plan \"" + plan.getNombre() + "\" esta desactivado o fuera de su vigencia");
        }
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

                    FacturaInscripcionService.ResultadoCalculoFactura calculo = facturaInscripcion.calcularTotalFactura(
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
            // Un pago ANULADO no suma al saldo ni es historial financiero vivo: una factura con solo pagos anulados
            // se trata como una sin pagos (antes quedaba vigente y cobrable sobre una inscripcion que ya no existe).
            boolean tienePagos = pagoRepository.findByFacturaId(factura.getId()).stream()
                    .anyMatch(pg -> pg.getEstado() != com.varcal.cheermanager.Models.Financiero.EstadoPago.Anulado);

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

}
