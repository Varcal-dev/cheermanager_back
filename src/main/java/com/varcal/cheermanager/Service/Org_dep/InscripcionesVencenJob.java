package com.varcal.cheermanager.Service.Org_dep;

import java.time.LocalDate;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.varcal.cheermanager.Service.JobLock;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

/** Diario 00:30 (Bogota): las inscripciones vencidas pasan a Inactiva. Quien renueva en la temporada siguiente ya tiene otra Activa. */
@Component
public class InscripcionesVencenJob {

    private static final Logger log = LoggerFactory.getLogger(InscripcionesVencenJob.class);

    private final TenantLookupRepository lookup;
    private final InscripcionVencimientoService servicio;
    private final JobLock lock;
    private SuscripcionService suscripciones;

    public InscripcionesVencenJob(TenantLookupRepository lookup, InscripcionVencimientoService servicio, JobLock lock) {
        this.lookup = lookup;
        this.servicio = servicio;
        this.lock = lock;
    }

    @Autowired(required = false)
    public void setSuscripciones(SuscripcionService suscripciones) {
        this.suscripciones = suscripciones;
    }

    @Scheduled(cron = "0 30 0 * * *", zone = "America/Bogota")
    public void ejecutar() {
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Bogota"));
        if (!lock.adquirir("INSCRIPCIONES_VENCEN", hoy.toString())) {
            return;
        }
        for (Integer clubId : lookup.idsClubesActivos()) {
            try {
                if (suscripciones != null && suscripciones.clubEnSoloLectura(clubId)) {
                    continue;
                }
                int n = AuditoriaService.comoSistema(() -> TenantContext.runAs(clubId, () -> servicio.vencerHasta(hoy)));
                if (n > 0) {
                    log.info("Club {}: {} inscripciones vencidas pasaron a Inactiva", clubId, n);
                }
            } catch (Exception e) {
                log.error("Vencimiento de inscripciones club {} fallo: {}", clubId, e.getMessage(), e);
            }
        }
    }
}
