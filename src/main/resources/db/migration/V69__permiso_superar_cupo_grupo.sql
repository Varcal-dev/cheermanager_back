-- Superar el cupo de un grupo (anadir un deportista a un grupo lleno) pasa a ser un permiso aparte.
-- Solo lo recibe el rol Administrador de cada club; quien solo tiene modificar_grupo ya no puede pasarse del cupo.
INSERT IGNORE INTO permisos (nombre) VALUES ('superar_cupo_grupo');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id
  FROM roles r JOIN permisos p ON p.nombre = 'superar_cupo_grupo'
 WHERE r.nombre = 'Administrador';
