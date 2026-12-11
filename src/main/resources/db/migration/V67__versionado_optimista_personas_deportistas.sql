-- Control de concurrencia optimista (JPA @Version) para Persona y Deportista.
-- El formulario de edicion envia de vuelta la version que leyo; si otro usuario guardo antes, la version ya no
-- coincide y el servidor responde 409 en vez de pisar el cambio ajeno. Columna aditiva: las filas existentes
-- quedan en 0 y ningun cliente que no envie version se rompe.
ALTER TABLE personas ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE deportistas ADD COLUMN version INT NOT NULL DEFAULT 0;
