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
 * Factura de una inscripcion: calculo del total (descuento del plan y del convenio, combinados multiplicando),
 * numeracion y alta. Lo usan la inscripcion (cobro unico y primer mes) y el cobro mensual.
 * (Antes vivia en InscripcionService.)
 */
@Service
public class FacturaInscripcionService {

    @Autowired
    private FacturaRepository facturaRepository;

    @Autowired
    private ConvenioRepository convenioRepository;

    @Autowired(required = false)
    private com.varcal.cheermanager.Service.Costos.CostoFacturaService costoFactura;

    // Construye y guarda una Factura para un plan (de inscripción o de
    // mensualidad) asociado a una inscripción. `periodo` va en null para
    // cobros únicos (inscripción) y en formato "yyyy-MM" para mensualidad.
    public Factura generarFacturaParaPlan(Inscripcion inscripcion, PlanPago plan, LocalDate fechaEmision,
            String periodo, String etiquetaConcepto) {
        Deportista deportista = inscripcion.getDeportista();
        ResultadoCalculoFactura calculo = calcularTotalFactura(plan, deportista, fechaEmision, etiquetaConcepto);

        Factura factura = new Factura();
        factura.setNumeroFactura(generarNumeroFactura(fechaEmision));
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
    public ResultadoCalculoFactura calcularTotalFactura(PlanPago planPago, Deportista deportista,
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

    public static class ResultadoCalculoFactura {
        public BigDecimal total;
        public Descuento descuentoAplicado;
        public String descripcion;
    }

    // Genera un número de factura único con formato FAC-{año}-{secuencial}.
    // El ano de la serie es el de la EMISION (no el de hoy): una factura de diciembre emitida en enero queda en la serie
    // de diciembre, igual que las facturas manuales.
    private String generarNumeroFactura(LocalDate fechaEmision) {
        String prefijo = "FAC-" + Year.of(fechaEmision.getYear()) + "-";
        long siguiente = facturaRepository.countByNumeroFacturaStartingWith(prefijo) + 1;

        String numero;
        do {
            numero = prefijo + String.format("%04d", siguiente);
            siguiente++;
        } while (facturaRepository.findByNumeroFactura(numero).isPresent());

        return numero;
    }
}
