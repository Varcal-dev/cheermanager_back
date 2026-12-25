package com.varcal.cheermanager.Service.Dashboard;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Dashboard.ResumenFinanzasDTO;
import com.varcal.cheermanager.DTO.Dashboard.ResumenFinanzasDTO.MorosidadPorPlanDTO;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Inventario.VentaRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** Tablero de finanzas: recaudo con las ventas a externos (F0-3) y morosidad por plan (F0-4). Sin base de datos. */
class DashboardFinanzasServiceTest {

    @Test
    void elRecaudoDelMesYLaTendenciaIncluyenLasVentasAExternos() {
        DashboardFinanzasService servicio = new DashboardFinanzasService();
        Fakes.inyectar(servicio, "facturaRepository", Fakes.proxy(FacturaRepository.class,
                new Repo().on("findByAnuladaFalse", a -> List.of()).on("findParaMorosidad", a -> List.of())));
        Fakes.inyectar(servicio, "pagoRepository", Fakes.proxy(PagoRepository.class, new Repo()
                .on("sumarMontoPagadoEnRango", a -> new BigDecimal("100000"))
                .on("pagadoPorFacturas", a -> Map.of())));
        Fakes.inyectar(servicio, "ventaRepository", Fakes.proxy(VentaRepository.class, new Repo()
                .on("sumarExternasEnRango", a -> new BigDecimal("35000"))
                .on("findByFechaBetweenAndAnuladaFalseOrderByFechaDesc", a -> List.of())));

        ResumenFinanzasDTO r = servicio.obtenerResumen();
        assertTrue(Fakes.igual("135000", r.getRecaudoMesActual()));
        assertEquals(6, r.getTendenciaUltimos6Meses().size());
        r.getTendenciaUltimos6Meses().forEach(m -> assertTrue(Fakes.igual("135000", m.getRecaudado())));
    }

    // ------------------------------------------------------------ morosidad por plan (F0-4)

    private static final LocalDate HOY = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();

    private final List<Factura> facturas = new ArrayList<>();
    private final Map<Integer, BigDecimal> pagado = new HashMap<>();

    /** Agrega "cuantas" facturas de 100.000 del plan (null = sin inscripcion) que vencen en "dias" desde hoy. */
    private void facturas(int cuantas, String plan, Integer dias, String yaPagado) {
        for (int i = 0; i < cuantas; i++) {
            Factura f = new Factura();
            f.setId(facturas.size() + 1);
            f.setFechaEmision(HOY.minusDays(40));
            f.setFechaVencimiento(dias == null ? null : HOY.plusDays(dias));
            f.setTotal(new BigDecimal("100000"));
            if (plan != null) {
                PlanPago planPago = new PlanPago();
                planPago.setNombre(plan);
                Inscripcion inscripcion = new Inscripcion();
                inscripcion.setPlanPago(planPago);
                f.setInscripcion(inscripcion);
            }
            facturas.add(f);
            pagado.put(f.getId(), new BigDecimal(yaPagado));
        }
    }

    private Map<String, MorosidadPorPlanDTO> morosidad() {
        DashboardFinanzasService servicio = new DashboardFinanzasService();
        Fakes.inyectar(servicio, "facturaRepository", Fakes.proxy(FacturaRepository.class,
                new Repo().on("findByAnuladaFalse", a -> facturas).on("findParaMorosidad", a -> facturas)));
        Fakes.inyectar(servicio, "pagoRepository", Fakes.proxy(PagoRepository.class, new Repo()
                .on("sumarMontoPagadoEnRango", a -> BigDecimal.ZERO)
                .on("pagadoPorFacturas", a -> pagado)));
        Fakes.inyectar(servicio, "ventaRepository", Fakes.proxy(VentaRepository.class, new Repo()
                .on("sumarExternasEnRango", a -> BigDecimal.ZERO)
                .on("findByFechaBetweenAndAnuladaFalseOrderByFechaDesc", a -> List.of())));
        return servicio.obtenerResumen().getMorosidadPorPlan().stream()
                .collect(Collectors.toMap(MorosidadPorPlanDTO::getNombrePlan, p -> p));
    }

    private static void comprobar(MorosidadPorPlanDTO p, long total, long vencidas, long enMora,
            Double sobreTotal, Double sobreVencidas) {
        assertEquals(total, p.getTotalFacturas(), p.toString());
        assertEquals(vencidas, p.getFacturasVencidas(), p.toString());
        assertEquals(enMora, p.getFacturasEnMora(), p.toString());
        assertEquals(sobreTotal, p.getPorcentajeSobreTotal(), p.toString());
        assertEquals(sobreVencidas, p.getPorcentajeSobreVencidas(), p.toString());
    }

    @Test
    void soloEstaEnMoraLoVencidoConSaldoYSeMideSobreTodasYSobreLasVencidas() {
        facturas(8, "Mensual", -5, "100000"); // vencidas y pagadas
        facturas(2, "Mensual", 5, "100000"); // pagadas antes de vencer
        facturas(3, "Mensual", 5, "0"); // con saldo, sin vencer
        facturas(1, "Mensual", 0, "0"); // vence hoy: todavia no esta en mora
        facturas(4, "Mensual", -20, "0"); // vencidas sin pagar
        facturas(1, "Mensual", -1, "0"); // vencio ayer
        facturas(1, "Mensual", -3, "40000"); // vencida con abono parcial

        comprobar(morosidad().get("Mensual"), 20, 14, 6, 30.0, 42.86);
    }

    @Test
    void unPlanSinNadaVencidoNoTieneMorosidadSobreVencidas() {
        facturas(2, "Nuevo", 10, "0");
        facturas(1, "Nuevo", null, "0"); // sin vencimiento no vence nunca

        comprobar(morosidad().get("Nuevo"), 3, 0, 0, 0.0, null);
    }

    @Test
    void lasFacturasSinInscripcionVanAparteYCadaPlanSeCuentaPorSeparado() {
        facturas(1, null, -2, "0");
        facturas(1, "Mensual", -2, "100000");

        Map<String, MorosidadPorPlanDTO> r = morosidad();
        assertEquals(2, r.size());
        comprobar(r.get("Sin plan asociado"), 1, 1, 1, 100.0, 100.0);
        comprobar(r.get("Mensual"), 1, 1, 0, 0.0, 0.0);
    }

    @Test
    void laSumaEnMoraCoincideConElEstadoDeLaPantallaDeFacturas() {
        facturas(2, "A", -1, "0");
        facturas(1, "A", 0, "0");
        facturas(1, "B", -9, "99999");
        facturas(1, "B", -9, "100000");
        facturas(1, null, null, "0");
        facturas(1, null, 3, "0");
        FacturaService facturaService = new FacturaService(null, null, Fakes.proxy(PagoRepository.class,
                new Repo().on("sumarMontoPagadoPorFactura", a -> pagado.get((Integer) a[0]))), null);

        long enPantalla = facturas.stream()
                .filter(f -> "EN_MORA".equals(facturaService.toResponseDTO(f).getEstadoCuenta())).count();

        assertEquals(3, enPantalla);
        assertEquals(enPantalla, morosidad().values().stream().mapToLong(MorosidadPorPlanDTO::getFacturasEnMora).sum());
    }

    @Test
    void laMorosidadUsaElPlanDeLaFacturaYAgrupaLosCobrosQueNoSonDePlan() {
        Inscripcion insc = new Inscripcion();
        PlanPago mensual = new PlanPago();
        mensual.setNombre("Mensual 2026");
        PlanPago antiguo = new PlanPago();
        antiguo.setNombre("Inscripcion 2025");
        insc.setPlanMensualidad(mensual);
        insc.setPlanPago(antiguo);

        Factura mensualidad = new Factura();
        mensualidad.setConcepto("MENSUALIDAD");
        mensualidad.setInscripcion(insc);
        Factura cuota = new Factura();
        cuota.setConcepto("INSCRIPCION");
        cuota.setInscripcion(insc);
        Factura tienda = new Factura();
        tienda.setConcepto("TIENDA");
        tienda.setInscripcion(insc);
        Factura rara = new Factura();
        rara.setConcepto("OTRO");

        assertEquals("Mensual 2026", DashboardFinanzasService.nombreDelPlan(mensualidad));
        assertEquals("Inscripcion 2025", DashboardFinanzasService.nombreDelPlan(cuota));
        assertEquals("Tienda", DashboardFinanzasService.nombreDelPlan(tienda));
        assertEquals("Otros cobros", DashboardFinanzasService.nombreDelPlan(rara));
        assertEquals("Sin plan asociado", DashboardFinanzasService.nombreDelPlan(new Factura()));
    }
}
