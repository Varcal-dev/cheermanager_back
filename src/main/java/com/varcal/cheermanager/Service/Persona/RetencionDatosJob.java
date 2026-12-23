package com.varcal.cheermanager.Service.Persona;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.varcal.cheermanager.Service.JobLock;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

/**
 * B2: retencion de los registros que guardan IP y correo. Cada domingo a las 3:00 (Bogota) borra, club por club,
 * lo mas antiguo que el plazo: auditoria (por defecto 24 meses) y log_acceso (12 meses). 0 desactiva la purga de esa
 * tabla. Se borra en lotes para no bloquear la tabla. Con varias instancias, JobLock deja correr a una sola.
 */
@Component
public class RetencionDatosJob {

    private static final Logger log = LoggerFactory.getLogger(RetencionDatosJob.class);
    static final int LOTE = 5000; // debe coincidir con el LIMIT de las sentencias

    private final JdbcTemplate jdbc;
    private final TenantLookupRepository lookup;
    private final JobLock lock;
    private final int mesesAuditoria;
    private final int mesesLogAcceso;

    public RetencionDatosJob(JdbcTemplate jdbc, TenantLookupRepository lookup, JobLock lock,
                             @Value("${app.retencion.auditoria-meses:24}") int mesesAuditoria,
                             @Value("${app.retencion.log-acceso-meses:12}") int mesesLogAcceso) {
        this.jdbc = jdbc;
        this.lookup = lookup;
        this.lock = lock;
        this.mesesAuditoria = mesesAuditoria;
        this.mesesLogAcceso = mesesLogAcceso;
    }

    @Scheduled(cron = "0 0 3 * * SUN", zone = "America/Bogota")
    public void ejecutar() {
        LocalDate hoy = LocalDate.now(ZoneId.of("America/Bogota"));
        if (!lock.adquirir("retencion-datos", hoy.toString())) {
            return;
        }
        purgar(LocalDateTime.now(ZoneId.of("America/Bogota")));
    }

    /** Borra lo anterior al plazo en cada club activo; devuelve {filas de auditoria, filas de log_acceso}. */
    int[] purgar(LocalDateTime ahora) {
        int auditoria = 0;
        int accesos = 0;
        for (Integer clubId : lookup.idsClubesActivos()) {
            try {
                if (mesesAuditoria > 0) {
                    LocalDateTime limite = ahora.minusMonths(mesesAuditoria);
                    int n;
                    do {
                        n = jdbc.update("DELETE FROM auditoria WHERE club_id = ? AND fecha < ? LIMIT 5000", clubId, limite);
                        auditoria += n;
                    } while (n == LOTE);
                }
                if (mesesLogAcceso > 0) {
                    LocalDateTime limite = ahora.minusMonths(mesesLogAcceso);
                    int n;
                    do {
                        n = jdbc.update("DELETE FROM log_acceso WHERE club_id = ? AND fecha < ? LIMIT 5000", clubId, limite);
                        accesos += n;
                    } while (n == LOTE);
                }
            } catch (RuntimeException e) {
                log.error("Retencion de datos: fallo en el club {}", clubId, e);
            }
        }
        if (auditoria + accesos > 0) {
            log.info("Retencion de datos: {} filas de auditoria y {} de log_acceso borradas", auditoria, accesos);
        }
        return new int[] { auditoria, accesos };
    }
}
