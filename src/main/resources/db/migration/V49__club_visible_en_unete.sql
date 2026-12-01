-- =============================================================================
-- V49: el club decide si aparece en la pagina publica "Unete" (opt-in).
--
-- Por defecto FALSE: ningun club aparece hasta que su administrador lo active (Pre-inscripciones -> "Aparecer en
-- Unete"). El directorio publico (GET /api/public/clubes) solo lista clubes con este indicador en TRUE.
-- Es re-ejecutable (comprueba information_schema antes de cambiar).
-- =============================================================================

SET @s = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
              AND table_name = 'clubes' AND column_name = 'visible_en_unete') = 0,
            'ALTER TABLE clubes ADD COLUMN visible_en_unete BOOLEAN NOT NULL DEFAULT FALSE',
            'DO 0');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
