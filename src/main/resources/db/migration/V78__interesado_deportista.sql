-- Conversion de interesado a deportista: guarda a que deportista dio origen (E10).
ALTER TABLE interesados ADD COLUMN deportista_id INT NULL;
ALTER TABLE interesados ADD KEY idx_interesados_deportista (deportista_id);
ALTER TABLE interesados ADD CONSTRAINT fk_interesados_deportista FOREIGN KEY (deportista_id) REFERENCES deportistas (id) ON DELETE SET NULL;
