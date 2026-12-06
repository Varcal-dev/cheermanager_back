-- =============================================================================
-- V62: Presupuesto mensual de gastos contra lo real (F2 2.4).
--  * presupuestos_gasto: una cifra por club, mes (AAAA-MM), categoria de gasto y centro de costo. centro_id = 0 significa
--    «sin centro especifico» (toda la categoria). Sin FK a centro por ese 0; el servicio valida que el centro exista.
--  * permisos ver_presupuesto (Administrador, Tesorero, Contador) y gestionar_presupuesto (Administrador, Tesorero).
-- =============================================================================
CREATE TABLE IF NOT EXISTS presupuestos_gasto (
    id           INT           NOT NULL AUTO_INCREMENT,
    club_id      INT           NOT NULL,
    periodo      CHAR(7)       NOT NULL,
    categoria_id INT           NOT NULL,
    centro_id    INT           NOT NULL DEFAULT 0,
    monto        DECIMAL(15,2) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_presupuesto (club_id, periodo, categoria_id, centro_id),
    CONSTRAINT fk_presupuesto_categoria FOREIGN KEY (categoria_id) REFERENCES categorias_gasto (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO permisos (nombre) VALUES ('ver_presupuesto'), ('gestionar_presupuesto');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'ver_presupuesto'
 WHERE r.nombre IN ('Administrador', 'Tesorero', 'Contador');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'gestionar_presupuesto'
 WHERE r.nombre IN ('Administrador', 'Tesorero');
