-- =============================================================================
-- V66: indices compuestos con club_id al frente en las tablas que mas crecen.
--
-- Medido con EXPLAIN ANALYZE en MySQL 8.0 con 150.000 filas por club (dos clubes en la misma tabla):
--  * auditoria: "los ultimos 50" leia y ordenaba todo el historial del club (211 ms) -> 0,12 ms.
--  * log_acceso: la comprobacion de intentos fallidos de cada login recorria todo el historial del club
--    (256 ms por intento) -> 0,015 ms. Accesos de un usuario 50 ms -> 0,14 ms; por rango 310 ms -> 0,009 ms.
--  * asistencias: el porcentaje de asistencia de un deportista cruzaba dos indices y leia ~120.000 entradas
--    (41 ms por deportista) -> 0,4 ms. Los rangos de fechas ya no recorren las filas de los demas clubes.
--
-- Todas estas tablas filtran por club_id (@TenantId), asi que el club va primero. Los indices de una sola
-- columna que ya existian (idx_*_club, idx_asistencias_fecha) se dejan: no estorban y quitarlos no es necesario.
-- =============================================================================

CREATE INDEX idx_auditoria_club_fecha            ON auditoria (club_id, fecha);
CREATE INDEX idx_auditoria_club_tabla_fecha      ON auditoria (club_id, tabla_afectada, fecha);

CREATE INDEX idx_log_acceso_club_fecha           ON log_acceso (club_id, fecha);
CREATE INDEX idx_log_acceso_club_email_fecha     ON log_acceso (club_id, email_intento, fecha);
CREATE INDEX idx_log_acceso_club_usuario_fecha   ON log_acceso (club_id, usuario_id, fecha);

CREATE INDEX idx_asistencias_club_fecha              ON asistencias (club_id, fecha);
CREATE INDEX idx_asistencias_club_deportista_fecha   ON asistencias (club_id, deportista_id, fecha);
