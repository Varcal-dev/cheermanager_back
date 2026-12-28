-- D10: una evaluacion de habilidad mal digitada se anula (no se borra): queda el rastro y el estado del
-- deportista se recalcula con las evaluaciones vigentes.
ALTER TABLE evaluaciones_habilidad ADD COLUMN anulada BIT(1) NOT NULL DEFAULT b'0';
ALTER TABLE evaluaciones_habilidad ADD COLUMN motivo_anulacion VARCHAR(300) NULL;
ALTER TABLE evaluaciones_habilidad ADD COLUMN anulada_por INT NULL;
ALTER TABLE evaluaciones_habilidad ADD COLUMN anulada_en DATETIME NULL;
