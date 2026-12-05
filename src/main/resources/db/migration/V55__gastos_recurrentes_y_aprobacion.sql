-- =============================================================================
-- V55: Gastos recurrentes y aprobacion opcional (F1 1.5).
--
--  * gastos_recurrentes: plantilla que genera la obligacion de cada periodo (cada 1, 2, 3, 6 o 12 meses, en un dia del
--    mes). La aprobacion se activa por plantilla.
--  * obligaciones: recurrente_id + periodo (YYYY-MM) con clave UNICA (club, plantilla, periodo): el trabajo programado
--    nunca duplica un periodo, ni siquiera si corre dos veces o en dos instancias. estado_aprobacion: APROBADA (por
--    defecto: todo lo existente), PENDIENTE (no se puede pagar) o RECHAZADA (queda anulada con su motivo).
--  * permiso aprobar_gasto: solo Administrador.
-- =============================================================================

CREATE TABLE IF NOT EXISTS gastos_recurrentes (
    id                   INT           NOT NULL AUTO_INCREMENT,
    club_id              INT           NOT NULL,
    tercero_id           INT           NOT NULL,
    categoria_id         INT           NULL,
    concepto             VARCHAR(200)  NOT NULL,
    subtotal             DECIMAL(15,2) NOT NULL,
    iva                  DECIMAL(15,2) NOT NULL DEFAULT 0,
    retenciones          DECIMAL(15,2) NOT NULL DEFAULT 0,
    tipo_soporte         VARCHAR(25)   NOT NULL,
    cada_meses           TINYINT       NOT NULL DEFAULT 1,
    dia_mes              TINYINT       NOT NULL DEFAULT 1,
    dias_para_pagar      INT           NOT NULL DEFAULT 0,
    desde                DATE          NOT NULL,
    hasta                DATE          NULL,
    requiere_aprobacion  BIT(1)        NOT NULL DEFAULT b'0',
    activa               BIT(1)        NOT NULL DEFAULT b'1',
    creado_por           INT           NULL,
    creado_en            DATETIME(6)   NULL,
    PRIMARY KEY (id),
    KEY idx_recurrente_club (club_id, activa),
    CONSTRAINT fk_recurrente_tercero FOREIGN KEY (tercero_id) REFERENCES terceros (id),
    CONSTRAINT fk_recurrente_categoria FOREIGN KEY (categoria_id) REFERENCES categorias_gasto (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE obligaciones
    ADD COLUMN recurrente_id     INT          NULL,
    ADD COLUMN periodo           VARCHAR(7)   NULL,
    ADD COLUMN estado_aprobacion VARCHAR(10)  NOT NULL DEFAULT 'APROBADA',
    ADD COLUMN aprobado_por      INT          NULL,
    ADD COLUMN aprobado_en       DATETIME(6)  NULL,
    ADD UNIQUE KEY uk_obligacion_recurrente_periodo (club_id, recurrente_id, periodo),
    ADD CONSTRAINT fk_obligacion_recurrente FOREIGN KEY (recurrente_id) REFERENCES gastos_recurrentes (id);

INSERT IGNORE INTO permisos (nombre) VALUES ('aprobar_gasto');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id
  FROM roles r JOIN permisos p ON p.nombre = 'aprobar_gasto'
 WHERE r.nombre = 'Administrador';
