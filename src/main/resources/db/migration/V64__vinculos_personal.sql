-- =============================================================================
-- V64: Vinculos del personal (F3 3.1): modalidad, vigencia y valor pactado de cada entrenador.
--  * Un entrenador puede tener varios vinculos a lo largo del tiempo (historial) pero nunca dos vigentes a la vez:
--    lo valida el servicio. Los cambios de tarifa son un vinculo nuevo.
--  * modalidad: LABORAL o PRESTACION_SERVICIOS. unidad del valor: HORA, SESION o MES.
--  * tercero_id: a quien se le pagara (3.2); opcional. Sin FK de club cruzado: el servicio valida con findById.
--  * permisos aparte, porque son datos personales y valores pactados: ver_vinculos_personal (Administrador, Tesorero,
--    Contador) y gestionar_vinculos_personal (Administrador).
-- =============================================================================
CREATE TABLE IF NOT EXISTS vinculos_personal (
    id            INT           NOT NULL AUTO_INCREMENT,
    club_id       INT           NOT NULL,
    entrenador_id INT           NOT NULL,
    tercero_id    INT           NULL,
    modalidad     VARCHAR(20)   NOT NULL,
    vigente_desde DATE          NOT NULL,
    vigente_hasta DATE          NULL,
    valor         DECIMAL(15,2) NOT NULL,
    unidad        VARCHAR(10)   NOT NULL,
    descripcion   VARCHAR(200)  NULL,
    anulado       BIT(1)        NOT NULL DEFAULT b'0',
    PRIMARY KEY (id),
    KEY idx_vinculo_entrenador (club_id, entrenador_id, vigente_desde),
    CONSTRAINT fk_vinculo_entrenador FOREIGN KEY (entrenador_id) REFERENCES entrenadores (id),
    CONSTRAINT fk_vinculo_tercero FOREIGN KEY (tercero_id) REFERENCES terceros (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO permisos (nombre) VALUES ('ver_vinculos_personal'), ('gestionar_vinculos_personal');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'ver_vinculos_personal'
 WHERE r.nombre IN ('Administrador', 'Tesorero', 'Contador');

INSERT IGNORE INTO rol_permisos (rol_id, permiso_id)
SELECT r.id, p.id FROM roles r JOIN permisos p ON p.nombre = 'gestionar_vinculos_personal'
 WHERE r.nombre IN ('Administrador');
