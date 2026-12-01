-- =============================================================================
-- V49 (F0-3): las ventas a compradores externos entran en la caja diaria.
--
-- Esas ventas no generan factura ni pago, asi que antes no aparecian en el cierre de caja. Los cierres que ya
-- existen se hicieron SIN ellas: la columna queda en 0 para esas filas, la caja conserva sus cifras (no se marcan
-- como desfasadas) y muestra aparte lo que quedo fuera. Al volver a cerrar un dia queda en 1.
-- Es re-ejecutable (comprueba information_schema antes del cambio).
-- =============================================================================

SET @s = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
              AND table_name = 'cierres_caja' AND column_name = 'incluye_ventas_externas') = 0,
            'ALTER TABLE cierres_caja ADD COLUMN incluye_ventas_externas BIT(1) NOT NULL DEFAULT b''0''',
            'DO 0');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
