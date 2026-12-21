-- Cierre de sesiones: un token emitido ANTES de este instante (ms desde 1970) ya no vale.
-- Se actualiza al cambiar o restablecer la clave. 0 = ninguna sesion cerrada.
ALTER TABLE usuarios ADD COLUMN sesiones_desde_ms BIGINT NOT NULL DEFAULT 0;
