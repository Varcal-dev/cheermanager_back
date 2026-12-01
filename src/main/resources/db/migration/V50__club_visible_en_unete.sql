-- =============================================================================
-- V50: el club decide si aparece en la pagina publica "Unete" (opt-in).
--
-- Por defecto FALSE: ningun club aparece hasta que su administrador lo active (Pre-inscripciones -> "Aparecer en
-- Unete"). El directorio publico (GET /api/public/clubes) solo lista clubes con este indicador en TRUE.
-- Es re-ejecutable (comprueba information_schema antes de cambiar).
-- Nacio como V49 y se renumero: V49 ya era V49__cierres_ventas_externas (ver docs/GUIA_OPERACION.md, seccion 10).
-- =============================================================================

SET @s = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
              AND table_name = 'clubes' AND column_name = 'visible_en_unete') = 0,
            'ALTER TABLE clubes ADD COLUMN visible_en_unete BOOLEAN NOT NULL DEFAULT FALSE',
            'DO 0');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
