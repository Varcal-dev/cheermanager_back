-- =============================================================================
-- V60: Centro de costo en cada factura y fecha de inicio en grupos (F2 2.2).
--
--  * grupo_deportista.fecha_inicio: desde cuando el deportista esta en el grupo. Las membresias existentes la reciben de
--    la fecha de inscripcion mas antigua del deportista (o de hoy si no tiene); en las ya cerradas nunca queda posterior a
--    fecha_fin. Asi una factura emitida en el pasado se reparte segun el grupo que el deportista tenia ese dia.
--  * Se quita el indice UNICO (grupo, deportista): impedia que alguien que salio de un grupo volviera a entrar a el, y
--    ahora el historial de membresias puede repetir el mismo grupo en periodos distintos.
--  * distribuciones_costo ya admite cualquier entidad_tipo: las facturas usan FACTURA (sin cambios de esquema).
--    No hay permisos nuevos: ver el reparto de una factura es ver_factura; corregirlo es gestionar_centros_costo.
-- =============================================================================

ALTER TABLE grupo_deportista ADD COLUMN fecha_inicio DATE NULL;

UPDATE grupo_deportista gd
   SET gd.fecha_inicio = COALESCE(
        (SELECT MIN(i.fecha_inscripcion) FROM inscripciones i WHERE i.deportista_id = gd.deportista_id), CURDATE());

UPDATE grupo_deportista SET fecha_inicio = fecha_fin WHERE fecha_fin IS NOT NULL AND fecha_inicio > fecha_fin;

ALTER TABLE grupo_deportista MODIFY COLUMN fecha_inicio DATE NOT NULL;

ALTER TABLE grupo_deportista DROP INDEX idx_grupo_deportista_grupo_entrenamiento_id_deportista_id_unique;

CREATE INDEX idx_grupo_deportista_vigencia ON grupo_deportista (club_id, deportista_id, fecha_inicio);
