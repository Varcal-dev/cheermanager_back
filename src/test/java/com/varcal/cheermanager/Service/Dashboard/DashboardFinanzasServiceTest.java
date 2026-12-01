package com.varcal.cheermanager.Service.Dashboard;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Dashboard.ResumenFinanzasDTO;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Inventario.VentaRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** El recaudo del tablero suma los pagos y las ventas a externos (F0-3). Sin base de datos. */
class DashboardFinanzasServiceTest {

    @Test
    void elRecaudoDelMesYLaTendenciaIncluyenLasVentasAExternos() {
        DashboardFinanzasService servicio = new DashboardFinanzasService();
        Fakes.inyectar(servicio, "facturaRepository", Fakes.proxy(FacturaRepository.class,
                new Repo().on("findByAnuladaFalse", a -> List.of())));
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
}
