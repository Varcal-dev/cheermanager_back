-- =============================================================================
-- V56 (F1 1.6): conciliacion de ingresos y egresos.
--
--  * movimientos_dinero: marca de conciliacion (quien y cuando) para egresos, pagos a terceros y traslados de cuentas
--    que no son efectivo. Los pagos de ingreso siguen conciliandose en `pagos` (V15) y no se duplican aqui.
--  * Mismo permiso de siempre (conciliar_pagos): no hay permisos nuevos.
-- =============================================================================

ALTER TABLE movimientos_dinero
    ADD COLUMN conciliado_en  DATETIME(6) NULL,
    ADD COLUMN conciliado_por INT         NULL;

CREATE INDEX idx_mov_club_fecha ON movimientos_dinero (club_id, fecha);
