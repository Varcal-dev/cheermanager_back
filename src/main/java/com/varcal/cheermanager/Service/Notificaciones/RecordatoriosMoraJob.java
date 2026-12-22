package com.varcal.cheermanager.Service.Notificaciones;

import java.time.LocalDate;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.varcal.cheermanager.DTO.Notificaciones.RecordatorioMoraResultadoDTO;
import com.varcal.cheermanager.Service.JobLock;
import com.varcal.cheermanager.Service.Clubes.FuncionesService;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

/**
 * Recordatorios de mora automaticos: todos los dias a las 8:00 (hora de Bogota), para cada club activo que
 * haya activado el envio automatico, avisa de las facturas en mora por los canales que el club marco.
 * La frecuencia por factura y canal (dias_entre_avisos) evita avisar todos los dias lo mismo.
 *
 * Se apaga del todo con RECORDATORIOS_AUTOMATICOS=false. Con varias instancias, JobLock deja que solo una
 * ejecute cada dia (si no, los avisos saldrian duplicados).
 */
@Component
public class RecordatoriosMoraJob {

    private static final Logger log = LoggerFactory.getLogger(RecordatoriosMoraJob.class);

    private final TenantLookupRepository lookup;
    private final RecordatorioMoraService service;
    private final FuncionesService funciones;
    private final JobLock lock;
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

    public RecordatoriosMoraJob(TenantLookupRepository lookup, RecordatorioMoraService service,
                                FuncionesService funciones, JobLock lock,
                                @Value("${app.recordatorios.automaticos:true}") boolean activa) {
        this.lookup = lookup;
        this.service = service;
        this.funciones = funciones;
        this.lock = lock;
        this.activa = activa;
    }

    @Scheduled(cron = "0 0 8 * * *", zone = "America/Bogota")
    public void ejecutar() {
        if (!activa) {
            return;
        }
        if (!lock.adquirir("RECORDATORIOS_MORA", LocalDate.now(ZoneId.of("America/Bogota")).toString())) {
            return; // otra instancia ya lo ejecuta hoy
        }
        for (Integer clubId : lookup.idsClubesActivos()) {
            try {
                // Suscripcion vencida o cancelada: el club solo puede consultar, tampoco la tarea automatica escribe.
                if (soloLectura(clubId)) {
                    continue;
                }
                // El envio manual ya lo frena el filtro de planes; la tarea automatica no pasa por el filtro, asi que
                // consulta el plan ella misma. Un club sin la funcion (o en su ventana de solo lectura) no recibe envios.
                if (!funciones.plena(clubId, "RECORDATORIOS_MORA")) {
                    continue;
                }
                RecordatorioMoraResultadoDTO r = com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService.comoSistema(() -> TenantContext.runAs(clubId, () -> service.ejecutarAutomatico()));
                if (r != null && (!r.enviados().isEmpty() || !r.fallidos().isEmpty())) {
                    log.info("Recordatorios de mora club {}: enviados {}, fallidos {}", clubId, r.enviados(), r.fallidos());
                }
            } catch (Exception e) {
                // Un club con problemas no debe impedir avisar a los demas.
                log.error("Recordatorios de mora club {} fallo: {}", clubId, e.getMessage(), e);
            }
        }
    }
}