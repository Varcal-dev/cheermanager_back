-- =============================================================================
-- V57 (F1 1.7a): periodos contables (mes entregado al contador), flujo de caja y rol Contador.
--
--  * periodos_contables: un mes por club ('YYYY-MM'). ENTREGADO bloquea gastos, pagos a terceros, egresos y traslados
--    con fecha en ese mes; reabrirlo exige motivo y la siguiente entrega sube la version.
--  * periodo_eventos: historial de entregas y reaperturas (quien, cuando, motivo, version).
--  * permisos nuevos: cerrar_periodo (Administrador y Tesorero), reabrir_periodo (solo Administrador) y
--    editar_codigo_contable (Administrador y Contador).
--  * rol Contador (solo consulta + codigo contable) para cada club existente; los nuevos lo reciben por RolesPlantilla.
-- =============================================================================

CREATE TABLE IF NOT EXISTS periodos_contables (
    id               INT          NOT NULL AUTO_INCREMENT,
    club_id          INT          NOT NULL,
    periodo          VARCHAR(7)   NOT NULL,
    estado           VARCHAR(12)  NOT NULL DEFAULT 'ABIERTO',
    version          INT          NOT NULL DEFAULT 0,
    entregado_por    INT          NULL,
    entregado_en     DATETIME(6)  NULL,
    reabierto_por    INT          NULL,
    reabierto_en     DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_periodo_club (club_id, periodo),
    KEY idx_periodos_club (club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS periodo_eventos (
    id          INT          NOT NULL AUTO_INCREMENT,
    club_id     INT          NOT NULL,
    periodo     VARCHAR(7)   NOT NULL,
    tipo        VARCHAR(12)  NOT NULL,
    version     INT          NOT NULL,
    motivo      VARCHAR(300) NULL,
    usuario_id  INT          NULL,
    creado_en   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_periodo_eventos (club_id, periodo)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO permisos (nombre) VALUES ('cerrar_periodo');
INSERT IGNORE INTO permisos (nombre) VALUES ('reabrir_periodo');
INSERT IGNORE INTO permisos (nombre) VALUES ('editar_codigo_contable');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre IN ('cerrar_periodo', 'reabrir_periodo', 'editar_codigo_contable')
 WHERE r.nombre = 'Administrador';

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'cerrar_periodo'
 WHERE r.nombre = 'Tesorero';

-- Rol Contador en cada club existente (solo consulta del modulo financiero + codigo contable)
INSERT IGNORE INTO roles (nombre, descripcion, club_id)
SELECT 'Contador', 'Consulta los registros financieros, asigna el codigo contable y descarga el paquete mensual', c.id FROM clubes c;

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre IN
 ('ver_tesoreria', 'ver_gastos', 'ver_terceros', 'ver_soportes', 'ver_caja', 'ver_factura', 'ver_pago',
  'generar_reporte_financiero', 'editar_codigo_contable', 'ver_dashboard', 'ver_dash_inicio', 'ver_mi_perfil', 'ver_permisos')
 WHERE r.nombre = 'Contador';
