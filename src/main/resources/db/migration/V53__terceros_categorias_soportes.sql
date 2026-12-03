-- =============================================================================
-- V53: Gastos (F1 1.3) - terceros, categorias de gasto y soportes (PDF o imagen).
--
--  * terceros: proveedores, contratistas, empleados u otros. UNA clase por tercero. Unico por documento dentro del club.
--    persona_id enlaza (opcional) con una persona del club. Nunca se borran: se desactivan.
--  * categorias_gasto: un nivel de subcategorias (padre_id) y codigo contable opcional que llena el contador.
--    Cada club existente recibe una lista base editable; los clubes nuevos la siembra ClubService.
--  * soportes: archivo (PDF/JPG/PNG/WebP) de un tercero o de un movimiento de dinero. Guarda la huella SHA-256 y quien lo
--    subio. La ruta es interna: se descarga solo por un endpoint autenticado y filtrado por club. No se borran: se
--    retiran con motivo.
--  * movimientos_dinero: tercero y categoria opcionales (egresos de 1.2).
--  * permisos: ver_terceros, gestionar_terceros, gestionar_categorias, ver_soportes, subir_soportes, retirar_soportes
--    (Administrador y Tesorero).
-- =============================================================================

CREATE TABLE IF NOT EXISTS terceros (
    id               INT          NOT NULL AUTO_INCREMENT,
    club_id          INT          NOT NULL,
    clase            VARCHAR(12)  NOT NULL,
    tipo_persona     VARCHAR(10)  NOT NULL,
    tipo_documento   VARCHAR(10)  NOT NULL,
    numero_documento VARCHAR(20)  NOT NULL,
    dv               VARCHAR(1)   NULL,
    nombre           VARCHAR(150) NOT NULL,
    factura          BIT(1)       NOT NULL DEFAULT b'0',
    email            VARCHAR(120) NULL,
    telefono         VARCHAR(30)  NULL,
    notas            VARCHAR(300) NULL,
    persona_id       INT          NULL,
    activo           BIT(1)       NOT NULL DEFAULT b'1',
    creado_en        DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tercero_club_documento (club_id, tipo_documento, numero_documento),
    KEY idx_terceros_club_nombre (club_id, nombre)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS categorias_gasto (
    id               INT         NOT NULL AUTO_INCREMENT,
    club_id          INT         NOT NULL,
    nombre           VARCHAR(80) NOT NULL,
    padre_id         INT         NULL,
    codigo_contable  VARCHAR(20) NULL,
    activa           BIT(1)      NOT NULL DEFAULT b'1',
    PRIMARY KEY (id),
    UNIQUE KEY uk_categoria_club_nombre (club_id, nombre),
    KEY idx_categorias_padre (padre_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS soportes (
    id              INT          NOT NULL AUTO_INCREMENT,
    club_id         INT          NOT NULL,
    entidad_tipo    VARCHAR(12)  NOT NULL,
    entidad_id      INT          NOT NULL,
    nombre_original VARCHAR(200) NOT NULL,
    tipo_mime       VARCHAR(50)  NOT NULL,
    tamano          INT          NOT NULL,
    sha256          CHAR(64)     NOT NULL,
    ruta            VARCHAR(300) NOT NULL,
    subido_por      INT          NULL,
    subido_en       DATETIME(6)  NULL,
    retirado        BIT(1)       NOT NULL DEFAULT b'0',
    motivo_retiro   VARCHAR(300) NULL,
    retirado_por    INT          NULL,
    retirado_en     DATETIME(6)  NULL,
    PRIMARY KEY (id),
    KEY idx_soportes_entidad (club_id, entidad_tipo, entidad_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE movimientos_dinero
    ADD COLUMN tercero_id   INT NULL,
    ADD COLUMN categoria_id INT NULL;

-- Categorias base de los clubes que ya existen.
INSERT IGNORE INTO categorias_gasto (club_id, nombre, activa)
SELECT c.id, n.nombre, b'1'
  FROM clubes c JOIN (
        SELECT 'Arrendamiento' AS nombre UNION ALL SELECT 'Servicios públicos' UNION ALL
        SELECT 'Honorarios y nómina' UNION ALL SELECT 'Entrenadores y jueces' UNION ALL
        SELECT 'Material deportivo' UNION ALL SELECT 'Uniformes' UNION ALL
        SELECT 'Eventos y competencias' UNION ALL SELECT 'Transporte y viajes' UNION ALL
        SELECT 'Mercadeo' UNION ALL SELECT 'Impuestos' UNION ALL
        SELECT 'Gastos bancarios' UNION ALL SELECT 'Otros') n;

INSERT IGNORE INTO permisos (nombre) VALUES ('ver_terceros');
INSERT IGNORE INTO permisos (nombre) VALUES ('gestionar_terceros');
INSERT IGNORE INTO permisos (nombre) VALUES ('gestionar_categorias');
INSERT IGNORE INTO permisos (nombre) VALUES ('ver_soportes');
INSERT IGNORE INTO permisos (nombre) VALUES ('subir_soportes');
INSERT IGNORE INTO permisos (nombre) VALUES ('retirar_soportes');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id
  FROM roles r JOIN permisos p ON p.nombre IN ('ver_terceros', 'gestionar_terceros', 'gestionar_categorias',
                                               'ver_soportes', 'subir_soportes', 'retirar_soportes')
 WHERE r.nombre IN ('Administrador', 'Tesorero');
