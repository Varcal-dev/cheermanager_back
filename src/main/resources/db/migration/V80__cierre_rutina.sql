-- Cierre de la evaluacion de rutina (decision 9): el back calcula % del maximo, deducciones,
-- puntaje final sobre 100 y banda (Novice). Antes solo existia en el front y el back guardaba la suma bruta.

ALTER TABLE niveles_competencia ADD COLUMN puntaje_maximo DECIMAL(6,2) NULL;
ALTER TABLE niveles_competencia ADD COLUMN umbral_excelente DECIMAL(5,2) NULL;
ALTER TABLE niveles_competencia ADD COLUMN umbral_superior DECIMAL(5,2) NULL;

-- Maximos de la rubrica. Los umbrales de banda de Novice quedan NULL hasta que el club los cargue.
UPDATE niveles_competencia SET puntaje_maximo = 42.50 WHERE modalidad = 'Prep';
UPDATE niveles_competencia SET puntaje_maximo = 50.00 WHERE modalidad = 'Elite';
UPDATE niveles_competencia SET puntaje_maximo = 10.00 WHERE nombre = 'Novice Tiny';
UPDATE niveles_competencia SET puntaje_maximo = 18.00 WHERE nombre = 'Novice Mini/Youth';

ALTER TABLE evaluaciones_rutina ADD COLUMN puntaje_maximo DECIMAL(6,2) NULL;
ALTER TABLE evaluaciones_rutina ADD COLUMN porcentaje DECIMAL(6,2) NULL;
ALTER TABLE evaluaciones_rutina ADD COLUMN deducciones_total DECIMAL(6,2) NULL;
ALTER TABLE evaluaciones_rutina ADD COLUMN puntaje_final DECIMAL(6,2) NULL;
ALTER TABLE evaluaciones_rutina ADD COLUMN banda VARCHAR(30) NULL;

CREATE TABLE IF NOT EXISTS evaluacion_rutina_deducciones (
    id INT NOT NULL AUTO_INCREMENT,
    evaluacion_rutina_id INT NOT NULL,
    tipo VARCHAR(20) NOT NULL,
    descripcion VARCHAR(200) NULL,
    cantidad INT NOT NULL,
    puntos_unitarios DECIMAL(6,2) NOT NULL,
    total DECIMAL(6,2) NOT NULL,
    club_id INT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_eval_rutina_deduccion_eval FOREIGN KEY (evaluacion_rutina_id)
        REFERENCES evaluaciones_rutina(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE INDEX idx_eval_rutina_deduccion_club ON evaluacion_rutina_deducciones (club_id);
CREATE INDEX idx_eval_rutina_deduccion_eval ON evaluacion_rutina_deducciones (evaluacion_rutina_id);
