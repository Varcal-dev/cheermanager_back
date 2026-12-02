-- =============================================================================
-- V52: Tesoreria (F1 1.2) - egresos, traslados entre cuentas y fecha de corte.
--
--  * cuentas_dinero.fecha_corte: desde cuando la cuenta lleva saldo (no se aceptan movimientos anteriores).
--  * movimientos_dinero:
--      clase    COBRO (los de 1.1: pagos y abonos de viaje), EGRESO (salida manual) o TRASLADO (entre cuentas).
--      Un traslado son DOS movimientos enlazados (enlace_id): egreso en la cuenta de origen e ingreso en la de
--      destino; no cuenta como ingreso ni gasto. Los EGRESO y TRASLADO no tienen origen externo: origen_id queda NULL
--      (la clave unica por origen sigue protegiendo a los cobros; MySQL admite varios NULL).
--      referencia, y motivo/usuario de la anulacion (nada se borra).
--  * permisos nuevos: registrar_egreso (egresos y traslados) y anular_movimiento (Administrador y Tesorero).
-- =============================================================================

ALTER TABLE cuentas_dinero
    ADD COLUMN fecha_corte DATE NULL;

ALTER TABLE movimientos_dinero
    MODIFY COLUMN origen_id INT NULL,
    ADD COLUMN clase            VARCHAR(10)  NOT NULL DEFAULT 'COBRO',
    ADD COLUMN enlace_id        INT          NULL,
    ADD COLUMN referencia       VARCHAR(100) NULL,
    ADD COLUMN motivo_anulacion VARCHAR(300) NULL,
    ADD COLUMN anulado_por      INT          NULL;

CREATE INDEX idx_mov_clase_fecha ON movimientos_dinero (club_id, clase, fecha);

INSERT IGNORE INTO permisos (nombre) VALUES ('registrar_egreso');
INSERT IGNORE INTO permisos (nombre) VALUES ('anular_movimiento');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id
  FROM roles r JOIN permisos p ON p.nombre IN ('registrar_egreso', 'anular_movimiento')
 WHERE r.nombre IN ('Administrador', 'Tesorero');
