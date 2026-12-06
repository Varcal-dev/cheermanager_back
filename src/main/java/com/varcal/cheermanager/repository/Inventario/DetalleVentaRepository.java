package com.varcal.cheermanager.repository.Inventario;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Inventario.DetalleVenta;

public interface DetalleVentaRepository extends JpaRepository<DetalleVenta, Integer> {

    /**
     * Ventas vigentes (no anuladas) del rango, agrupadas por producto. Cada fila:
     * [productoId, nombre, unidades, ingreso, unidadesConCosto, ingresoConCosto, costo].
     * «Con costo» = lineas cuyo costo se congelo al vender (F2 2.5); las demas son ventas sin costo.
     */
    @Query("select p.id, p.nombre, sum(d.cantidad), sum(d.subtotal), "
            + "sum(case when d.costoUnitario is not null then d.cantidad else 0 end), "
            + "sum(case when d.costoUnitario is not null then d.subtotal else 0 end), "
            + "sum(case when d.costoUnitario is not null then d.costoUnitario * d.cantidad else 0 end) "
            + "from DetalleVenta d join d.venta v join d.productoVariante pv join pv.producto p "
            + "where v.fecha between :desde and :hasta and v.anulada = false "
            + "group by p.id, p.nombre order by p.nombre")
    List<Object[]> margenPorProducto(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);
}
