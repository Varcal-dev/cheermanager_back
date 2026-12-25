package com.varcal.cheermanager.Service.Dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.varcal.cheermanager.DTO.Dashboard.ResumenFinanzasDTO;
import com.varcal.cheermanager.DTO.Dashboard.ResumenFinanzasDTO.MorosidadPorPlanDTO;
import com.varcal.cheermanager.DTO.Dashboard.ResumenFinanzasDTO.TendenciaMensualDTO;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Inventario.VentaRepository;

@Service
public class DashboardFinanzasService {

    private static final DateTimeFormatter FORMATO_MES = DateTimeFormatter.ofPattern("yyyy-MM");

    @Autowired
    private FacturaRepository facturaRepository;

    @Autowired
    private PagoRepository pagoRepository;

    @Autowired
    private VentaRepository ventaRepository;

    /** Ventana de la morosidad por plan: lo emitido en los ultimos 12 meses mas toda la mora vigente. */
    static final int MESES_MOROSIDAD = 12;

    public ResumenFinanzasDTO obtenerResumen() {
        ResumenFinanzasDTO dto = new ResumenFinanzasDTO();

        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        LocalDate inicioMes = hoy.withDayOfMonth(1);
        LocalDate finMes = hoy.withDayOfMonth(hoy.lengthOfMonth());

        dto.setRecaudoMesActual(recaudado(inicioMes, finMes));

        List<Factura> facturas = facturaRepository.findByAnuladaFalse();

        calcularCarteraYFacturadoDelMes(dto, facturas, inicioMes, finMes);
        dto.setMorosidadPorPlan(calcularMorosidadPorPlan(
                facturaRepository.findParaMorosidad(hoy.minusMonths(MESES_MOROSIDAD), hoy), hoy));

        BigDecimal ventasTienda = ventaRepository.findByFechaBetweenAndAnuladaFalseOrderByFechaDesc(inicioMes, finMes).stream()
                .map(v -> v.getTotal())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        dto.setIngresoTiendaMesActual(ventasTienda);

        dto.setTendenciaUltimos6Meses(calcularTendencia());

        return dto;
    }

    // Recorre las facturas una sola vez para calcular en el mismo paso:
    // cartera pendiente total, cuántas tienen saldo, cuánto se facturó este
    // mes, y cuánto de lo facturado este mes tiene descuento aplicado.
    private void calcularCarteraYFacturadoDelMes(ResumenFinanzasDTO dto, List<Factura> facturas,
            LocalDate inicioMes, LocalDate finMes) {
        BigDecimal pendienteTotal = BigDecimal.ZERO;
        long facturasConSaldo = 0;
        BigDecimal facturadoMes = BigDecimal.ZERO;
        BigDecimal facturadoConDescuentoMes = BigDecimal.ZERO;

        Map<Integer, BigDecimal> pagadoPorFactura = pagoRepository.pagadoPorFacturas(
                facturas.stream().map(Factura::getId).toList());
        for (Factura f : facturas) {
            BigDecimal pagado = pagadoPorFactura.getOrDefault(f.getId(), BigDecimal.ZERO);
            BigDecimal saldo = f.getTotal().subtract(pagado);
            if (saldo.signum() > 0) {
                pendienteTotal = pendienteTotal.add(saldo);
                facturasConSaldo++;
            }

            boolean esDelMes = !f.getFechaEmision().isBefore(inicioMes) && !f.getFechaEmision().isAfter(finMes);
            if (esDelMes) {
                facturadoMes = facturadoMes.add(f.getTotal());
                if (f.getDescuento() != null) {
                    facturadoConDescuentoMes = facturadoConDescuentoMes.add(f.getTotal());
                }
            }
        }

        dto.setCarteraPendienteTotal(pendienteTotal);
        dto.setFacturasConSaldoPendiente(facturasConSaldo);
        dto.setFacturadoMesActual(facturadoMes);
        // Nota: esto es "cuánto se facturó a clientes que tenían descuento
        // aplicado", NO "cuánto se dejó de cobrar por el descuento" — calcular
        // eso último exigiría reconstruir el precio de lista antes del
        // descuento, y no hay suficiente info en Factura para hacerlo sin
        // suponer cómo se aplicó el porcentaje al crearla.
        dto.setIngresoConDescuentoMesActual(facturadoConDescuentoMes);
    }

    /**
     * Por plan: cuantas facturas vigentes hay, cuantas ya vencieron y cuantas de esas siguen con saldo (en mora).
     * Vencida = vencimiento anterior a hoy (la que vence hoy todavia no lo esta, y una sin vencimiento no vence), la
     * misma regla de FacturaService y ReportesService: la suma de "en mora" de todos los planes coincide con ellos.
     */
    private List<MorosidadPorPlanDTO> calcularMorosidadPorPlan(List<Factura> facturas, LocalDate hoy) {
        Map<String, long[]> conteoPorPlan = new HashMap<>(); // [total, vencidas, enMora]

        Map<Integer, BigDecimal> pagadoPorFactura = pagoRepository.pagadoPorFacturas(
                facturas.stream().map(Factura::getId).toList());
        for (Factura f : facturas) {
            String nombrePlan = nombreDelPlan(f);

            BigDecimal pagado = pagadoPorFactura.getOrDefault(f.getId(), BigDecimal.ZERO);
            boolean vencida = f.getFechaVencimiento() != null && f.getFechaVencimiento().isBefore(hoy);
            boolean enMora = vencida && f.getTotal().subtract(pagado).signum() > 0;

            long[] contadores = conteoPorPlan.computeIfAbsent(nombrePlan, k -> new long[3]);
            contadores[0]++;
            if (vencida) {
                contadores[1]++;
            }
            if (enMora) {
                contadores[2]++;
            }
        }

        List<MorosidadPorPlanDTO> resultado = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : conteoPorPlan.entrySet()) {
            long[] c = entry.getValue();
            MorosidadPorPlanDTO item = new MorosidadPorPlanDTO();
            item.setNombrePlan(entry.getKey());
            item.setTotalFacturas(c[0]);
            item.setFacturasVencidas(c[1]);
            item.setFacturasEnMora(c[2]);
            item.setPorcentajeSobreTotal(porcentaje(c[2], c[0]));
            item.setPorcentajeSobreVencidas(porcentaje(c[2], c[1]));
            resultado.add(item);
        }
        return resultado;
    }

    /**
     * El plan de LA FACTURA, no el actual de la inscripcion: una mensualidad es del plan de mensualidad y la cuota de
     * inscripcion del plan de inscripcion. Tienda, evento, viaje y demas cobros se agrupan por su concepto (antes
     * caian todos en "Sin plan asociado").
     */
    static String nombreDelPlan(Factura f) {
        String concepto = f.getConcepto();
        boolean delPlan = concepto == null || "MENSUALIDAD".equals(concepto) || "INSCRIPCION".equals(concepto);
        if (!delPlan) {
            return switch (concepto) {
                case "TIENDA" -> "Tienda";
                case "EVENTO" -> "Eventos";
                case "VIAJE" -> "Viajes";
                case "UNIFORME" -> "Uniformes";
                default -> "Otros cobros";
            };
        }
        var inscripcion = f.getInscripcion();
        if (inscripcion == null) {
            return "Sin plan asociado";
        }
        var plan = "MENSUALIDAD".equals(concepto) ? inscripcion.getPlanMensualidad() : inscripcion.getPlanPago();
        return plan != null ? plan.getNombre() : "Sin plan asociado";
    }

    // Recaudo mes a mes de los últimos 6 meses completos (incluyendo el
    // actual).
    private List<TendenciaMensualDTO> calcularTendencia() {
        List<TendenciaMensualDTO> tendencia = new ArrayList<>();
        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();

        for (int i = 5; i >= 0; i--) {
            LocalDate mesRef = hoy.minusMonths(i);
            LocalDate inicio = mesRef.withDayOfMonth(1);
            LocalDate fin = mesRef.withDayOfMonth(mesRef.lengthOfMonth());

            TendenciaMensualDTO item = new TendenciaMensualDTO();
            item.setMes(inicio.format(FORMATO_MES));
            item.setRecaudado(recaudado(inicio, fin));
            tendencia.add(item);
        }
        return tendencia;
    }

    /** Pagos "Pagado" mas las ventas a compradores externos, que no generan pago. */
    private BigDecimal recaudado(LocalDate desde, LocalDate hasta) {
        return pagoRepository.sumarMontoPagadoEnRango(desde, hasta)
                .add(ventaRepository.sumarExternasEnRango(desde, hasta));
    }

    /** Con dos decimales; null si no hay sobre que calcularlo. */
    private Double porcentaje(long parte, long de) {
        return de > 0 ? redondear(parte * 100.0 / de) : null;
    }

    private double redondear(double valor) {
        return Math.round(valor * 100.0) / 100.0;
    }
}