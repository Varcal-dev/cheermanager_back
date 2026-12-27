-- Tryouts como pruebas de ingreso (D6): un interesado (aun sin ficha de deportista) se evalua con una plantilla,
-- queda APROBADO o RECHAZADO y, si se aprueba, se convierte en deportista desde Pre-inscripciones.
CREATE TABLE IF NOT EXISTS `tryout_candidatos` (
    `id` INT NOT NULL AUTO_INCREMENT,
    `club_id` INT NOT NULL,
    `plantilla_id` INT NOT NULL,
    `interesado_id` INT NOT NULL,
    `fecha` DATE NOT NULL,
    `decision` VARCHAR(12) NOT NULL DEFAULT 'PENDIENTE',
    `nota` VARCHAR(300) NULL,
    `decidido_en` DATETIME NULL,
    `creado_en` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uq_tryout_candidato` (`plantilla_id`, `interesado_id`, `fecha`),
    KEY `idx_tryout_candidatos_club` (`club_id`),
    CONSTRAINT `chk_tryout_decision` CHECK (`decision` IN ('PENDIENTE', 'APROBADO', 'RECHAZADO')),
    CONSTRAINT `fk_tryout_cand_plantilla` FOREIGN KEY (`plantilla_id`) REFERENCES `evaluacion_plantillas` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_tryout_cand_interesado` FOREIGN KEY (`interesado_id`) REFERENCES `interesados` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `tryout_puntajes` (
    `id` INT NOT NULL AUTO_INCREMENT,
    `club_id` INT NOT NULL,
    `candidato_id` INT NOT NULL,
    `criterio_id` INT NOT NULL,
    `puntaje` INT NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uq_tryout_puntaje` (`candidato_id`, `criterio_id`),
    KEY `idx_tryout_puntajes_club` (`club_id`),
    CONSTRAINT `chk_tryout_puntaje` CHECK (`puntaje` BETWEEN 0 AND 10),
    CONSTRAINT `fk_tryout_punt_candidato` FOREIGN KEY (`candidato_id`) REFERENCES `tryout_candidatos` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_tryout_punt_criterio` FOREIGN KEY (`criterio_id`) REFERENCES `criterios_evaluacion` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
