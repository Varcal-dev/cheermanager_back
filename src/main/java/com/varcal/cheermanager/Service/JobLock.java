package com.varcal.cheermanager.Service;

import java.lang.management.ManagementFactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Candado para tareas programadas cuando hay VARIAS instancias del API. Cada instancia intenta registrar
 * (job, clave) en job_ejecuciones; solo la primera lo logra y ejecuta la tarea. La clave suele ser la fecha del dia.
 * Si la base falla, devuelve false: es mejor omitir un dia un aviso que enviarlo duplicado.
 */
@Component
public class JobLock {

    private static final Logger log = LoggerFactory.getLogger(JobLock.class);

    private final JdbcTemplate jdbc;
    private final String instancia = ManagementFactory.getRuntimeMXBean().getName();

    public JobLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** true si esta instancia obtuvo el derecho a ejecutar (job, clave). */
    public boolean adquirir(String job, String clave) {
        try {
            int n = jdbc.update("INSERT IGNORE INTO job_ejecuciones (job, clave, instancia) VALUES (?, ?, ?)",
                    job, clave, instancia);
            if (n == 1) {
                jdbc.update("DELETE FROM job_ejecuciones WHERE job = ? AND iniciado < (NOW() - INTERVAL 60 DAY)", job);
            }
            return n == 1;
        } catch (RuntimeException e) {
            log.error("No se pudo tomar el candado {} {}; se omite esta ejecucion", job, clave, e);
            return false;
        }
    }
}
