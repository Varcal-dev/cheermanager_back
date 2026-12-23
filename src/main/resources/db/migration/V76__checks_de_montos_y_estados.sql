-- V76: invariantes de dinero y estados en la base de datos (el servicio ya los exige; aqui quedan como red final).
-- Si esta migracion falla en una base con datos antiguos, hay filas que violan la regla: encontrarlas con el
-- SELECT del comentario de cada CHECK, corregirlas y volver a desplegar.

-- pagos: monto positivo y estado conocido.   SELECT id FROM pagos WHERE monto <= 0 OR estado NOT IN (...);
ALTER TABLE pagos
  ADD CONSTRAINT ck_pagos_monto CHECK (monto > 0),
  ADD CONSTRAINT ck_pagos_estado CHECK (estado IN ('Pagado', 'Pendiente', 'Vencido', 'Anulado'));

-- facturas: el total no es negativo (puede ser 0 con un descuento del 100 %).   SELECT id FROM facturas WHERE total < 0;
ALTER TABLE facturas
  ADD CONSTRAINT ck_facturas_total CHECK (total >= 0);

-- tesoreria: el monto siempre es positivo y el tipo da el sentido.
ALTER TABLE movimientos_dinero
  ADD CONSTRAINT ck_movimientos_monto CHECK (monto > 0),
  ADD CONSTRAINT ck_movimientos_tipo CHECK (tipo IN ('INGRESO', 'EGRESO'));

-- gastos: subtotal y total positivos, estado de aprobacion conocido; pagos y aplicaciones positivos.
ALTER TABLE obligaciones
  ADD CONSTRAINT ck_obligaciones_montos CHECK (subtotal > 0 AND total > 0),
  ADD CONSTRAINT ck_obligaciones_aprobacion CHECK (estado_aprobacion IN ('APROBADA', 'PENDIENTE', 'RECHAZADA'));

ALTER TABLE pagos_aplicaciones
  ADD CONSTRAINT ck_pagos_aplicaciones_monto CHECK (monto > 0);

ALTER TABLE pagos_tercero
  ADD CONSTRAINT ck_pagos_tercero_monto CHECK (monto > 0);

-- Listados y reportes de facturas filtran por club y por fecha de emision o por vigentes/anuladas.
ALTER TABLE facturas
  ADD INDEX idx_facturas_club_fecha (club_id, fecha_emision),
  ADD INDEX idx_facturas_club_anulada (club_id, anulada);
