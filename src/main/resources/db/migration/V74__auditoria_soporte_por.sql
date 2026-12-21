-- Quien de la plataforma actuo cuando el cambio se hizo desde una sesion de soporte (NULL = el propio usuario).
ALTER TABLE auditoria ADD COLUMN soporte_por VARCHAR(255) NULL;
