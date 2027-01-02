-- Pedidos de uniforme: estado y anulacion (un pedido anulado no se factura mas).
ALTER TABLE pedidos_uniforme
    ADD COLUMN estado VARCHAR(10) NOT NULL DEFAULT 'ACTIVO',
    ADD COLUMN motivo_anulacion VARCHAR(255) NULL,
    ADD COLUMN anulado_por INT NULL,
    ADD COLUMN anulado_en DATETIME NULL;
