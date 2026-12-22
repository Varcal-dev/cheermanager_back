package com.varcal.cheermanager.Service.Gastos;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

/**
 * Genera los gastos recurrentes de cada club activo. Corre todos los dias a las 6:30 (hora de Bogota) y es idempotente:
 * la clave unica (plantilla, periodo) impide duplicar. Si el servidor estuvo apagado, se pone al dia solo (hasta 12
 * periodos). Se apaga con GASTOS_RECURRENTES_AUTOMATICO=false. Pensado para UNA sola instancia del backend; con mas,
 * la clave unica sigue evitando duplicados.
 */
@Component
public class GastosRecurrentesJob {

    private static final Logger log = LoggerFactory.getLogger(GastosRecurrentesJob.class);
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    public record Resumen(int generadas, List<String> errores) {
    }

    private final TenantLookupRepository lookup;
    private final GastoRecurrenteService servicio;
    private final boolean activa;

    // Opcional (las pruebas arman el job a mano): con el, un club en solo lectura se salta.
    private com.varcal.cheermanager.Service.Clubes.SuscripcionService suscripciones;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSuscripciones(com.varcal.cheermanager.Service.Clubes.SuscripcionService suscripciones) {
        this.suscripciones = suscripciones;
    }

    private boolean soloLectura(Integer clubId) {
        return suscripciones != null && suscripciones.clubEnSoloLectura(clubId);
    }

    public GastosRecurrentesJob(TenantLookupRepository lookup, GastoRecurrenteService servicio,
            @Value("${app.gastos.recurrentes.automatico:true}") boolean activa) {
        this.lookup = lookup;
        this.servicio = servicio;
        this.activa = activa;
    }

    @Scheduled(cron = "0 30 6 * * *", zone = "America/Bogota")
    public void ejecutar() {
        ejecutarPara(LocalDate.now(BOGOTA));
    }

    /** Separado de ejecutar() para poder probarlo con una fecha concreta. */
    public void ejecutarPara(LocalDate hoy) {
        if (!activa) return;
        for (Integer clubId : lookup.idsClubesActivos()) {
            try {
                // Suscripcion vencida o cancelada: el club solo puede consultar, tampoco la tarea automatica escribe.
                if (soloLectura(clubId)) {
                    continue;
                }
                Resumen r = com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService.comoSistema(() -> TenantContext.runAs(clubId, () -> generarClubActual(hoy)));
                if (r.generadas() > 0 || !r.errores().isEmpty()) {
                    log.info("Gastos recurrentes club {}: {} generados, {} errores", clubId, r.generadas(), r.errores().size());
                }
                r.errores().forEach(e -> log.warn("Gastos recurrentes club {}: {}", clubId, e));
            } catch (Exception e) {
                // Un club con problemas no debe impedir que se generen los demas.
                log.error("Gastos recurrentes club {} fallo: {}", clubId, e.getMessage(), e);
            }
        }
    }

    /** Genera lo que falte del club del contexto actual. Una plantilla con problemas no frena a las demas. */
    public Resumen generarClubActual(LocalDate hoy) {
        int total = 0;
        List<String> errores = new ArrayList<>();
        for (Integer id : servicio.idsActivos()) {
            try {
                total += servicio.generar(id, hoy);
            } catch (org.springframework.dao.DataIntegrityViolationException e) {
                // otro proceso genero el mismo periodo a la vez: la clave unica lo impidio, no es un error
                log.info("Gasto recurrente {} ya estaba generado por otro proceso", id);
            } catch (RuntimeException e) {
                errores.add(e.getMessage());
            }
        }
        return new Resumen(total, errores);
    }
}
