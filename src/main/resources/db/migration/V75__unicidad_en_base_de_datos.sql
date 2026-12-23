-- V75: la unicidad deja de depender solo de un "existe?" en el servicio (dos solicitudes simultaneas lo saltan).
-- Cada indice UNIQUE va precedido de una limpieza de duplicados que NO pierde informacion:
--   * evaluaciones: los duplicados se copian a evaluaciones_duplicadas_v75 antes de borrarlos (se conserva el ultimo).
--   * usuarios: al usuario repetido se le quita el vinculo con la persona (el usuario sigue existiendo).
--   * asignaciones de entrenador: las activas repetidas se cierran (fecha_fin), no se borran.
--   * consentimientos: los vigentes repetidos se marcan revocados por duplicado, no se borran.
--   * wompi_transacciones: el wompi_id repetido se vacia en las filas posteriores.

-- ---------------------------------------------------------------- 1) evaluaciones
CREATE TABLE IF NOT EXISTS evaluaciones_duplicadas_v75 AS
SELECT e.* FROM evaluaciones e WHERE 1 = 0;

INSERT INTO evaluaciones_duplicadas_v75
SELECT e.*
  FROM evaluaciones e
  JOIN (SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY club_id, deportista_id, criterio_id, fecha
                                                      ORDER BY id DESC) AS rn
                          FROM evaluaciones) t
         WHERE t.rn > 1) d ON d.id = e.id;

DELETE e FROM evaluaciones e
  JOIN (SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY club_id, deportista_id, criterio_id, fecha
                                                      ORDER BY id DESC) AS rn
                          FROM evaluaciones) t
         WHERE t.rn > 1) d ON d.id = e.id;

ALTER TABLE evaluaciones
  ADD UNIQUE KEY uk_evaluacion_deportista_criterio_fecha (club_id, deportista_id, criterio_id, fecha);

-- ---------------------------------------------------------------- 2) usuarios.persona_id
UPDATE usuarios u
  JOIN (SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY persona_id
                                                      ORDER BY activo DESC, ultimo_acceso DESC, id ASC) AS rn
                          FROM usuarios WHERE persona_id IS NOT NULL) t
         WHERE t.rn > 1) d ON d.id = u.id
   SET u.persona_id = NULL;

ALTER TABLE usuarios
  ADD UNIQUE KEY uk_usuarios_persona (persona_id);

-- ---------------------------------------------------------------- 3) asignacion ACTIVA entrenador-grupo
UPDATE grupo_entrenador g
  JOIN (SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY club_id, grupo_entrenamiento_id, entrenador_id
                                                      ORDER BY id DESC) AS rn
                          FROM grupo_entrenador WHERE fecha_fin IS NULL) t
         WHERE t.rn > 1) d ON d.id = g.id
   SET g.fecha_fin = COALESCE(g.fecha_inicio, CURDATE());

-- "activa" = sin fecha de fin; la columna generada vale 1 si esta activa y NULL si no (NULL no choca en un UNIQUE).
ALTER TABLE grupo_entrenador
  ADD COLUMN activa_clave TINYINT GENERATED ALWAYS AS (IF(fecha_fin IS NULL, 1, NULL)) VIRTUAL,
  ADD UNIQUE KEY uk_ge_activa (club_id, grupo_entrenamiento_id, entrenador_id, activa_clave);

-- ---------------------------------------------------------------- 4) consentimiento vigente por titular y tipo
UPDATE consentimientos c
  JOIN (SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY club_id, titular_id, tipo
                                                      ORDER BY fecha_otorgado DESC, id DESC) AS rn
                          FROM consentimientos WHERE fecha_revocado IS NULL) t
         WHERE t.rn > 1) d ON d.id = c.id
   SET c.fecha_revocado = NOW(),
       c.motivo_revocacion = 'Duplicado vigente: reemplazado por uno mas reciente (migracion V75)';

ALTER TABLE consentimientos
  ADD COLUMN vigente_clave TINYINT GENERATED ALWAYS AS (IF(fecha_revocado IS NULL, 1, NULL)) VIRTUAL,
  ADD UNIQUE KEY uk_consent_vigente (club_id, titular_id, tipo, vigente_clave);

-- ---------------------------------------------------------------- 5) wompi_id de las transacciones
UPDATE wompi_transacciones w
  JOIN (SELECT id FROM (SELECT id, ROW_NUMBER() OVER (PARTITION BY wompi_id ORDER BY id ASC) AS rn
                          FROM wompi_transacciones WHERE wompi_id IS NOT NULL) t
         WHERE t.rn > 1) d ON d.id = w.id
   SET w.mensaje = LEFT(CONCAT('wompi_id repetido: ', w.wompi_id, ' (V75)'), 300),
       w.wompi_id = NULL;

ALTER TABLE wompi_transacciones
  ADD UNIQUE KEY uk_wompi_id (wompi_id);
