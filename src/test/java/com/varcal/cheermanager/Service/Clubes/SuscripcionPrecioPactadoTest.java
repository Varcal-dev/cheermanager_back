package com.varcal.cheermanager.Service.Clubes;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Clubes.Club;
import com.varcal.cheermanager.Models.Clubes.PlanSaas;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;
import com.varcal.cheermanager.repository.Clubes.PlanSaasRepository;
import com.varcal.cheermanager.repository.Clubes.SuscripcionPagoRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** Precio pactado por club (V71): prevalece sobre el del plan y se reinicia al cambiar de plan. */
class SuscripcionPrecioPactadoTest {

    static class LookupFalso extends TenantLookupRepository {
        @Override
        public long contarDeportistasActivos(int clubId) { return 0; }
    }

    static PlanSaas plan(int id, String precio) {
        PlanSaas p = new PlanSaas();
        p.setId(id);
        p.setCodigo("P" + id);
        p.setNombre("Plan " + id);
        p.setPrecioMensual(new BigDecimal(precio));
        return p;
    }

    final Club club = new Club();

    SuscripcionService servicio() {
        club.setId(2);
        club.setNombre("Club");
        club.setSlug("club");
        club.setPlanId(1);
        Repo clubes = new Repo().on("findById", a -> Optional.of(club)).on("save", a -> a[0]);
        Repo planes = new Repo().on("findById", a -> Optional.of(((Integer) a[0]) == 1 ? plan(1, "200000") : plan(2, "350000")));
        return new SuscripcionService(Fakes.proxy(ClubRepository.class, clubes), Fakes.proxy(PlanSaasRepository.class, planes),
                Fakes.proxy(SuscripcionPagoRepository.class, new Repo()), new LookupFalso());
    }

    static SuscripcionService.ActualizarRequest req(Integer planId, String pactado, Boolean quitar) {
        return new SuscripcionService.ActualizarRequest(planId, null, null, null, null, null, null, null,
                pactado == null ? null : new BigDecimal(pactado), quitar);
    }

    @Test
    void sin_precio_pactado_se_cobra_el_del_plan() {
        SuscripcionService.Resumen r = servicio().resumen(2);
        assertEquals(0, new BigDecimal("200000").compareTo(r.precioMensual()));
        assertNull(r.precioPactado());
        assertEquals(0, new BigDecimal("200000").compareTo(r.precioPlan()));
    }

    @Test
    void el_precio_pactado_prevalece_y_deja_ver_el_de_lista() {
        SuscripcionService s = servicio();
        SuscripcionService.Resumen r = s.actualizar(2, req(null, "150000", null));
        assertEquals(0, new BigDecimal("150000").compareTo(r.precioMensual()));
        assertEquals(0, new BigDecimal("150000").compareTo(r.precioPactado()));
        assertEquals(0, new BigDecimal("200000").compareTo(r.precioPlan()));
    }

    @Test
    void quitar_el_precio_pactado_vuelve_al_del_plan() {
        SuscripcionService s = servicio();
        s.actualizar(2, req(null, "150000", null));
        SuscripcionService.Resumen r = s.actualizar(2, req(null, null, true));
        assertNull(r.precioPactado());
        assertEquals(0, new BigDecimal("200000").compareTo(r.precioMensual()));
    }

    @Test
    void cambiar_de_plan_reinicia_el_precio_pactado() {
        SuscripcionService s = servicio();
        s.actualizar(2, req(null, "150000", null));
        SuscripcionService.Resumen r = s.actualizar(2, req(2, null, null));
        assertNull(r.precioPactado());
        assertEquals(0, new BigDecimal("350000").compareTo(r.precioMensual()));
    }

    @Test
    void cambiar_de_plan_y_pactar_en_la_misma_operacion_conserva_lo_nuevo() {
        SuscripcionService s = servicio();
        SuscripcionService.Resumen r = s.actualizar(2, req(2, "300000", null));
        assertEquals(0, new BigDecimal("300000").compareTo(r.precioMensual()));
    }

    @Test
    void precio_pactado_negativo_o_con_demasiados_decimales_se_rechaza() {
        SuscripcionService s = servicio();
        assertThrows(RuntimeException.class, () -> s.actualizar(2, req(null, "-5", null)));
        assertThrows(RuntimeException.class, () -> s.actualizar(2, req(null, "1.234", null)));
        assertNull(club.getPrecioPactado());
    }
}
