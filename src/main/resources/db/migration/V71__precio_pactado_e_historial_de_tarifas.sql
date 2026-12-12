-- =============================================================================
-- V71: administracion de planes desde la pantalla del superadmin.
--
--  1. clubes.precio_pactado: precio mensual propio de un club (p. ej. Enterprise). Si existe, prevalece sobre el
--     precio del plan al cobrar (Wompi) y en el resumen de la suscripcion.
--     Un cambio de precio del plan "solo a nuevos" o "a clientes elegidos" se implementa congelando el precio
--     anterior de los demas clubes en esta columna; por eso no hace falta ningun otro concepto.
--  2. historial_tarifas: bitacora de cambios de precios, limites, paquetes, funciones por plan y excepciones.
--     Tabla de PLATAFORMA (sin club_id): se lee y escribe con SQL directo.
-- Idempotente.
-- =============================================================================

SET @c := (SELECT COUNT(*) FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'clubes' AND column_name = 'precio_pactado');
SET @sql := IF(@c = 0, 'ALTER TABLE clubes ADD COLUMN precio_pactado DECIMAL(12,2) NULL', 'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS historial_tarifas (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  fecha          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  usuario        VARCHAR(80)  NULL,
  tipo           VARCHAR(12)  NOT NULL,
  referencia_id  INT          NULL,
  referencia     VARCHAR(120) NULL,
  campo          VARCHAR(40)  NOT NULL,
  valor_anterior VARCHAR(200) NULL,
  valor_nuevo    VARCHAR(200) NULL,
  alcance        VARCHAR(20)  NULL,
  nota           VARCHAR(300) NULL,
  PRIMARY KEY (id),
  KEY idx_historial_tarifas_fecha (fecha),
  KEY idx_historial_tarifas_ref (tipo, referencia_id, fecha)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
