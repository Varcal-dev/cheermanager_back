-- F2 2.3: informe de costo y margen por centro, grupo, deportista y temporada.
INSERT IGNORE INTO permisos (nombre) VALUES ('ver_costos_margen');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'ver_costos_margen'
 WHERE r.nombre IN ('Administrador', 'Tesorero', 'Contador');
