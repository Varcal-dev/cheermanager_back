-- =============================================================================
-- V63: Costo de compra en inventario (F2 2.5).
--  * producto_variantes.costo_promedio: costo promedio ponderado por unidad (NULL = sin costo registrado).
--  * movimientos_inventario: costo_unitario (el de la compra, o el promedio al que salio), proveedor (tercero) y referencia.
--    Una entrada con costo NO crea un gasto (no se cuenta dos veces): solo valora el inventario.
--  * detalles_venta.costo_unitario: costo congelado al vender; NULL en ventas anteriores (quedan «sin costo»).
-- Sin permisos nuevos: costo y compra con los de inventario; el informe de margen de tienda con ver_costos_margen.
-- =============================================================================
ALTER TABLE producto_variantes ADD COLUMN costo_promedio DECIMAL(15,4) NULL;

ALTER TABLE movimientos_inventario
    ADD COLUMN costo_unitario DECIMAL(15,4) NULL,
    ADD COLUMN proveedor_id   INT           NULL,
    ADD COLUMN referencia     VARCHAR(60)   NULL;

ALTER TABLE detalles_venta ADD COLUMN costo_unitario DECIMAL(15,4) NULL;
