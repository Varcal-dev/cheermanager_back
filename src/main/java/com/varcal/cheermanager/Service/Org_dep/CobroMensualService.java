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

/**
 * Cobro mensual de mensualidades: genera la factura del periodo de cada inscripcion activa, una sola por
 * periodo aunque el job y el boton manual corran a la vez. (Antes vivia en InscripcionService.)
 */
@Service
public class CobroMensualService {

    @Autowired
    private InscripcionRepository inscripcionRepository;

    @Autowired
    private FacturaRepository facturaRepository;

    @Autowired
    private PlatformTransactionManager txManager;

    @Autowired
    private FacturaInscripcionService facturaInscripcion;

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

            // Plan de mensualidad desactivado o fuera de su vigencia: deja de facturar (a los ya inscritos tambien).
            if (!inscripcion.getPlanMensualidad().vigenteEn(fechaEmision)) {
                resumen.setOmitidasPorPlan(resumen.getOmitidasPorPlan() + 1);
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
                    facturaInscripcion.generarFacturaParaPlan(fresca, fresca.getPlanMensualidad(), fechaEmision, periodo, "Mensualidad");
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
}
