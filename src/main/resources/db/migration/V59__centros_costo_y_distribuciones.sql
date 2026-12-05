-- =============================================================================
-- V59: Centros de costo y reparto de gastos (F2 2.1).
--
--  * centros_costo: catalogo por club (GRUPO, EVENTO, ADMINISTRACION, INSTALACION, OTRO). Un centro puede apuntar a un
--    grupo o a un evento existente (grupo_id / evento_id) sin duplicarlos. Cada club existente recibe «Administración».
--  * distribuciones_costo: lineas del reparto de un gasto (entidad_tipo OBLIGACION) o de una plantilla recurrente
--    (RECURRENTE). porcentaje siempre; valor solo en OBLIGACION (la suma de los valores es el total del gasto).
--    Un gasto sin lineas queda «sin asignar».
--  * permiso gestionar_centros_costo: Administrador y Tesorero. Ver el reparto: ver_gastos. Repartir un gasto:
--    registrar_gasto.
-- =============================================================================

CREATE TABLE IF NOT EXISTS centros_costo (
    id         INT          NOT NULL AUTO_INCREMENT,
    club_id    INT          NOT NULL,
    nombre     VARCHAR(80)  NOT NULL,
    tipo       VARCHAR(15)  NOT NULL,
    grupo_id   INT          NULL,
    evento_id  INT          NULL,
    activo     BIT(1)       NOT NULL DEFAULT b'1',
    creado_en  DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_centro_nombre (club_id, nombre),
    KEY idx_centro_club (club_id, activo)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS distribuciones_costo (
    id           INT           NOT NULL AUTO_INCREMENT,
    club_id      INT           NOT NULL,
    entidad_tipo VARCHAR(12)   NOT NULL,
    entidad_id   INT           NOT NULL,
    centro_id    INT           NOT NULL,
    porcentaje   DECIMAL(7,4)  NOT NULL,
    valor        DECIMAL(15,2) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_distribucion (club_id, entidad_tipo, entidad_id, centro_id),
    KEY idx_distribucion_centro (club_id, centro_id),
    CONSTRAINT fk_distribucion_centro FOREIGN KEY (centro_id) REFERENCES centros_costo (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO centros_costo (club_id, nombre, tipo, activo, creado_en)
SELECT c.id, 'Administración', 'ADMINISTRACION', b'1', NOW(6) FROM clubes c;

INSERT IGNORE INTO permisos (nombre) VALUES ('gestionar_centros_costo');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'gestionar_centros_costo'
 WHERE r.nombre IN ('Administrador', 'Tesorero');
