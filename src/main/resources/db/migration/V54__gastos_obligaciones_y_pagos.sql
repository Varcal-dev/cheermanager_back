-- =============================================================================
-- V54: Gastos y cuentas por pagar (F1 1.4).
--
--  * obligaciones: cada gasto del club con un tercero. Subtotal, IVA y retenciones se COPIAN del soporte; el total
--    (subtotal + IVA - retenciones) lo calcula el servidor. El saldo y el estado se calculan con las aplicaciones: no se
--    digitan. Nada se borra: se anula con motivo y usuario.
--  * pagos_tercero: dinero que sale de una cuenta hacia un tercero (pago o anticipo). Cada pago genera UN movimiento de
--    tesoreria (origen PAGO_TERCERO, unico por uk_mov_origen). Lo no aplicado a obligaciones queda como saldo a favor.
--  * pagos_aplicaciones: a que obligacion se aplico cuanto de cada pago.
--  * soportes: admite entidad OBLIGACION (sin cambio de esquema).
--  * permisos: ver_gastos, registrar_gasto, pagar_gasto, anular_gasto (Administrador y Tesorero).
-- =============================================================================

CREATE TABLE IF NOT EXISTS obligaciones (
    id                INT           NOT NULL AUTO_INCREMENT,
    club_id           INT           NOT NULL,
    tercero_id        INT           NOT NULL,
    categoria_id      INT           NULL,
    concepto          VARCHAR(200)  NOT NULL,
    fecha_emision     DATE          NOT NULL,
    fecha_vencimiento DATE          NOT NULL,
    subtotal          DECIMAL(15,2) NOT NULL,
    iva               DECIMAL(15,2) NOT NULL DEFAULT 0,
    retenciones       DECIMAL(15,2) NOT NULL DEFAULT 0,
    total             DECIMAL(15,2) NOT NULL,
    tipo_soporte      VARCHAR(25)   NOT NULL,
    numero_soporte    VARCHAR(60)   NULL,
    cufe              VARCHAR(100)  NULL,
    anulada           BIT(1)        NOT NULL DEFAULT b'0',
    motivo_anulacion  VARCHAR(300)  NULL,
    anulada_por       INT           NULL,
    anulada_en        DATETIME(6)   NULL,
    creado_por        INT           NULL,
    creado_en         DATETIME(6)   NULL,
    PRIMARY KEY (id),
    KEY idx_obligacion_tercero (club_id, tercero_id),
    KEY idx_obligacion_vence (club_id, fecha_vencimiento),
    CONSTRAINT fk_obligacion_tercero FOREIGN KEY (tercero_id) REFERENCES terceros (id),
    CONSTRAINT fk_obligacion_categoria FOREIGN KEY (categoria_id) REFERENCES categorias_gasto (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS pagos_tercero (
    id               INT           NOT NULL AUTO_INCREMENT,
    club_id          INT           NOT NULL,
    tercero_id       INT           NOT NULL,
    cuenta_id        INT           NOT NULL,
    tipo             VARCHAR(10)   NOT NULL,
    fecha            DATE          NOT NULL,
    monto            DECIMAL(15,2) NOT NULL,
    referencia       VARCHAR(100)  NULL,
    movimiento_id    INT           NULL,
    anulado          BIT(1)        NOT NULL DEFAULT b'0',
    motivo_anulacion VARCHAR(300)  NULL,
    anulado_por      INT           NULL,
    anulado_en       DATETIME(6)   NULL,
    creado_por       INT           NULL,
    creado_en        DATETIME(6)   NULL,
    PRIMARY KEY (id),
    KEY idx_pago_tercero (club_id, tercero_id),
    CONSTRAINT fk_pago_tercero_tercero FOREIGN KEY (tercero_id) REFERENCES terceros (id),
    CONSTRAINT fk_pago_tercero_cuenta FOREIGN KEY (cuenta_id) REFERENCES cuentas_dinero (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS pagos_aplicaciones (
    id            INT           NOT NULL AUTO_INCREMENT,
    club_id       INT           NOT NULL,
    pago_id       INT           NOT NULL,
    obligacion_id INT           NOT NULL,
    monto         DECIMAL(15,2) NOT NULL,
    anulada       BIT(1)        NOT NULL DEFAULT b'0',
    creado_en     DATETIME(6)   NULL,
    PRIMARY KEY (id),
    KEY idx_aplicacion_obligacion (club_id, obligacion_id),
    KEY idx_aplicacion_pago (club_id, pago_id),
    CONSTRAINT fk_aplicacion_pago FOREIGN KEY (pago_id) REFERENCES pagos_tercero (id),
    CONSTRAINT fk_aplicacion_obligacion FOREIGN KEY (obligacion_id) REFERENCES obligaciones (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO permisos (nombre) VALUES ('ver_gastos');
INSERT IGNORE INTO permisos (nombre) VALUES ('registrar_gasto');
INSERT IGNORE INTO permisos (nombre) VALUES ('pagar_gasto');
INSERT IGNORE INTO permisos (nombre) VALUES ('anular_gasto');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id
  FROM roles r JOIN permisos p ON p.nombre IN ('ver_gastos', 'registrar_gasto', 'pagar_gasto', 'anular_gasto')
 WHERE r.nombre IN ('Administrador', 'Tesorero');
