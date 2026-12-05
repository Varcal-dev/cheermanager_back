-- F1 1.7b: descarga del paquete mensual para el contador (ZIP con CSV y soportes del mes entregado).
INSERT IGNORE INTO permisos (nombre) VALUES ('descargar_paquete_contable');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'descargar_paquete_contable'
 WHERE r.nombre IN ('Administrador', 'Tesorero', 'Contador');
