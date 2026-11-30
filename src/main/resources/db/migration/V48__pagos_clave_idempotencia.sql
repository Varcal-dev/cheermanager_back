-- =============================================================================
-- V48 (F-1): clave de idempotencia en pagos.
--
-- El front genera una clave por solicitud de "registrar pago" y la reenvia si el usuario reintenta tras un
-- error de red. Si ya existe un pago del club con esa clave, el servidor devuelve ese pago en vez de crear otro
-- (un abono parcial repetido no se detecta de otra forma: la suma sigue siendo <= total de la factura).
--
-- Columna NULL (los pagos existentes, los de ventas y los de clientes antiguos no llevan clave) con indice
-- UNIQUE (club_id, clave_idempotencia): MySQL permite varios NULL en un indice UNIQUE, asi que no afecta a las
-- filas actuales. El indice es el respaldo final; la logica normal esta en PagoService.registrarPago.
-- Es re-ejecutable (comprueba information_schema antes de cada cambio).
-- =============================================================================

SET @s = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
              AND table_name = 'pagos' AND column_name = 'clave_idempotencia') = 0,
            'ALTER TABLE pagos ADD COLUMN clave_idempotencia VARCHAR(64) NULL',
            'DO 0');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE()
              AND table_name = 'pagos' AND index_name = 'uk_pagos_clave_idempotencia') = 0,
            'CREATE UNIQUE INDEX uk_pagos_clave_idempotencia ON pagos (club_id, clave_idempotencia)',
            'DO 0');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
