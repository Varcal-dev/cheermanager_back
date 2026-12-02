-- =============================================================================
-- V51: Tesoreria (F1 1.1) - cuentas de dinero y libro de movimientos.
--
--  * cuentas_dinero: donde esta el dinero del club (caja en efectivo, banco, ...). saldo_inicial + movimientos = saldo.
--  * metodo_pago_cuenta: a que cuenta entra cada metodo de pago (Efectivo -> Caja, el resto -> Banco), editable.
--  * movimientos_dinero: libro de entradas/salidas. Un movimiento por origen (PAGO, VIAJE_ABONO): la clave unica
--    (club_id, origen_tipo, origen_id) hace idempotente el registro. Anular el origen anula el movimiento (no se borra).
--    SOLO se registran los pagos nuevos: el historico anterior a esta version no entra al libro.
--  * viaje_abonos: ahora guardan el metodo de pago y se pueden anular (con motivo); un abono anulado no suma.
--  * permisos nuevos: ver_tesoreria, gestionar_cuentas (Administrador y Tesorero). Clubes nuevos: RolesPlantilla.
--  * cada club existente recibe «Caja general» y «Banco principal» con su mapeo de metodos; los clubes nuevos los
--    siembra ClubService.
-- =============================================================================

CREATE TABLE IF NOT EXISTS cuentas_dinero (
    id             INT           NOT NULL AUTO_INCREMENT,
    club_id        INT           NOT NULL,
    nombre         VARCHAR(80)   NOT NULL,
    tipo           VARCHAR(20)   NOT NULL,
    saldo_inicial  DECIMAL(14,2) NOT NULL DEFAULT 0,
    activa         BIT(1)        NOT NULL DEFAULT b'1',
    creada_en      DATETIME(6)   NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cuenta_club_nombre (club_id, nombre),
    KEY idx_cuentas_club (club_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS metodo_pago_cuenta (
    id              INT NOT NULL AUTO_INCREMENT,
    club_id         INT NOT NULL,
    metodo_pago_id  INT NOT NULL,
    cuenta_id       INT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_metodo_cuenta (club_id, metodo_pago_id),
    KEY idx_mpc_cuenta (cuenta_id),
    CONSTRAINT fk_mpc_metodo FOREIGN KEY (metodo_pago_id) REFERENCES metodos_pago (id),
    CONSTRAINT fk_mpc_cuenta FOREIGN KEY (cuenta_id) REFERENCES cuentas_dinero (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS movimientos_dinero (
    id             INT           NOT NULL AUTO_INCREMENT,
    club_id        INT           NOT NULL,
    cuenta_id      INT           NOT NULL,
    tipo           VARCHAR(10)   NOT NULL,
    monto          DECIMAL(14,2) NOT NULL,
    fecha          DATE          NOT NULL,
    concepto       VARCHAR(200)  NOT NULL,
    origen_tipo    VARCHAR(20)   NOT NULL,
    origen_id      INT           NOT NULL,
    anulado        BIT(1)        NOT NULL DEFAULT b'0',
    anulado_en     DATETIME(6)   NULL,
    usuario_id     INT           NULL,
    creado_en      DATETIME(6)   NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mov_origen (club_id, origen_tipo, origen_id),
    KEY idx_mov_cuenta_fecha (club_id, cuenta_id, fecha),
    CONSTRAINT fk_mov_cuenta FOREIGN KEY (cuenta_id) REFERENCES cuentas_dinero (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE viaje_abonos
    ADD COLUMN metodo_pago_id   INT          NULL,
    ADD COLUMN anulado          BIT(1)       NOT NULL DEFAULT b'0',
    ADD COLUMN motivo_anulacion VARCHAR(300) NULL,
    ADD COLUMN fecha_anulacion  DATETIME(6)  NULL,
    ADD COLUMN anulado_por      INT          NULL;

-- Cuentas por defecto de los clubes que ya existen.
INSERT IGNORE INTO cuentas_dinero (club_id, nombre, tipo, saldo_inicial, activa, creada_en)
SELECT c.id, 'Caja general', 'EFECTIVO', 0, b'1', NOW(6) FROM clubes c;
INSERT IGNORE INTO cuentas_dinero (club_id, nombre, tipo, saldo_inicial, activa, creada_en)
SELECT c.id, 'Banco principal', 'BANCO', 0, b'1', NOW(6) FROM clubes c;

-- Efectivo -> Caja general; cualquier otro metodo -> Banco principal.
INSERT IGNORE INTO metodo_pago_cuenta (club_id, metodo_pago_id, cuenta_id)
SELECT cu.club_id, m.id, cu.id
  FROM cuentas_dinero cu JOIN metodos_pago m
    ON (cu.nombre = 'Caja general' AND m.metodo = 'Efectivo')
    OR (cu.nombre = 'Banco principal' AND m.metodo <> 'Efectivo');

INSERT IGNORE INTO permisos (nombre) VALUES ('ver_tesoreria');
INSERT IGNORE INTO permisos (nombre) VALUES ('gestionar_cuentas');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id
  FROM roles r JOIN permisos p ON p.nombre IN ('ver_tesoreria', 'gestionar_cuentas')
 WHERE r.nombre IN ('Administrador', 'Tesorero');
