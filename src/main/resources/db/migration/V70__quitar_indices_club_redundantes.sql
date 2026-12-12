-- V70: elimina los indices de una sola columna club_id que ya cubre otro indice con club_id como primera columna
-- (unicos, claves foraneas compuestas o de consulta). Cada uno solo cuesta escritura y espacio.
-- Las claves foraneas siguen respaldadas por el indice compuesto.

ALTER TABLE asistencias DROP INDEX idx_asistencias_club;
ALTER TABLE auditoria DROP INDEX idx_auditoria_club;
ALTER TABLE categorias_producto DROP INDEX idx_categorias_producto_club;
ALTER TABLE cierres_caja DROP INDEX idx_cierres_club;
ALTER TABLE convenios DROP INDEX idx_convenios_club;
ALTER TABLE cuentas_dinero DROP INDEX idx_cuentas_club;
ALTER TABLE deportistas DROP INDEX idx_deportistas_club;
ALTER TABLE divisiones DROP INDEX idx_divisiones_club;
ALTER TABLE eventos DROP INDEX idx_eventos_club;
ALTER TABLE facturas DROP INDEX idx_facturas_club;
ALTER TABLE grupo_deportista DROP INDEX idx_grupo_deportista_club;
ALTER TABLE historial_nivel_deportista DROP INDEX idx_historial_nivel_deportista_club;
ALTER TABLE historial_planes_deportista DROP INDEX idx_historial_planes_deportista_club;
ALTER TABLE inscripciones DROP INDEX idx_inscripciones_club;
ALTER TABLE log_acceso DROP INDEX idx_log_acceso_club;
ALTER TABLE niveles DROP INDEX idx_niveles_club;
ALTER TABLE pagos DROP INDEX idx_pagos_club;
ALTER TABLE periodos_contables DROP INDEX idx_periodos_club;
ALTER TABLE personas DROP INDEX idx_personas_club;
ALTER TABLE planes_pago DROP INDEX idx_planes_pago_club;
ALTER TABLE producto_variantes DROP INDEX idx_producto_variantes_club;
ALTER TABLE productos DROP INDEX idx_productos_club;
ALTER TABLE roles DROP INDEX idx_roles_club;
