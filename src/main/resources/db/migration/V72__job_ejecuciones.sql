-- Candado de tareas programadas: con varias instancias del API, solo una ejecuta cada tarea por dia
-- (INSERT con clave primaria (job, clave); la que lo logra, corre). Tabla de plataforma: sin club_id.
CREATE TABLE job_ejecuciones (
    job       VARCHAR(60)  NOT NULL,
    clave     VARCHAR(60)  NOT NULL,
    instancia VARCHAR(120) NOT NULL,
    iniciado  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (job, clave)
);
