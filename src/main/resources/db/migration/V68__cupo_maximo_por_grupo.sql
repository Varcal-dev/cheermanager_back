-- =============================================================================
-- V68: cupo maximo por grupo de entrenamiento.
--
-- Hasta ahora el cupo salia de la categoria (categorias_nivel.cantidad_max). Ahora cada grupo tiene el suyo:
-- se pide al crearlo y se puede cambiar al editarlo. Superarlo NO bloquea: el sistema avisa y el entrenador o
-- el director decide si el deportista se queda (ver GrupoEntrenamientoService.agregarDeportistaAGrupo).
--
-- NULL = el grupo no tiene cupo propio; en ese caso se usa el de su categoria (si la categoria tiene uno).
-- Los grupos existentes quedan en NULL y siguen comportandose exactamente igual que antes.
-- =============================================================================

ALTER TABLE grupos_entrenamiento ADD COLUMN cupo_maximo INT NULL;
