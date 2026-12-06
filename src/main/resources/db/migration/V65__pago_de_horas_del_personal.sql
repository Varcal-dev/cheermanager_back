-- =============================================================================
-- V65: Pago de horas del personal como obligacion (F3 3.2).
--  * horas_entrenador.obligacion_id: el gasto que pago esa hora (NULL = sin pagar). Una columna, un solo gasto: una hora no
--    se paga dos veces. valor_hora y vinculo_id son la foto del valor pactado al liquidar.
--  * Al anular el gasto el servicio suelta sus horas (obligacion_id vuelve a NULL).
--  * permiso liquidar_horas_personal (Administrador, Tesorero).
-- =============================================================================
ALTER TABLE horas_entrenador
    ADD COLUMN obligacion_id INT NULL,
    ADD COLUMN valor_hora    DECIMAL(15,2) NULL,
    ADD COLUMN vinculo_id    INT NULL,
    ADD KEY idx_horas_obligacion (obligacion_id);

INSERT IGNORE INTO permisos (nombre) VALUES ('liquidar_horas_personal');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'liquidar_horas_personal'
 WHERE r.nombre IN ('Administrador', 'Tesorero');
