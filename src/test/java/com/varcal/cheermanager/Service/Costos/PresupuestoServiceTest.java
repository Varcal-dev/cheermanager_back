package com.varcal.cheermanager.Service.Costos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Costos.PresupuestoGasto;
import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.repository.Costos.CentroCostoRepository;
import com.varcal.cheermanager.repository.Costos.DistribucionCostoRepository;
import com.varcal.cheermanager.repository.Costos.PresupuestoGastoRepository;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** F2 2.4: presupuesto mensual contra real. Categorias 1 Arrendamiento y 2 Transporte; centros 1 Grupo Élite, 2 Administración (3 inactivo). */
class PresupuestoServiceTest {
    List<PresupuestoGasto> filas;
    List<Object[]> realCat, realDet;
    int seq;
    PresupuestoService s;

    static BigDecimal b(String v) { return new BigDecimal(v); }
    static Object[] cat(Integer c, String v) { return new Object[] { c, b(v) }; }
    static Object[] det(Integer c, int centro, String v) { return new Object[] { c, centro, b(v) }; }

    @BeforeEach
    void preparar() {
        filas = new ArrayList<>(); realCat = new ArrayList<>(); realDet = new ArrayList<>(); seq = 1;
        var presRepo = Fakes.proxy(PresupuestoGastoRepository.class, new Repo()
                .on("save", a -> {
                    PresupuestoGasto p = (PresupuestoGasto) a[0];
                    if (p.getId() == null) { p.setId(seq++); filas.add(p); }
                    return p;
                })
                .on("delete", a -> { filas.remove(a[0]); return null; })
                .on("findByPeriodo", a -> filas.stream().filter(p -> p.getPeriodo().equals(a[0])).toList())
                .on("findByPeriodoAndCategoriaIdAndCentroId", a -> filas.stream().filter(p -> p.getPeriodo().equals(a[0])
                        && p.getCategoriaId().equals(a[1]) && p.getCentroId().equals(a[2])).findFirst())
                .on("findByPeriodoBetweenOrderByPeriodoAscCategoriaIdAscCentroIdAsc", a -> filas.stream()
                        .filter(p -> p.getPeriodo().compareTo((String) a[0]) >= 0 && p.getPeriodo().compareTo((String) a[1]) <= 0)
                        .sorted(Comparator.comparing(PresupuestoGasto::getPeriodo)).toList()));
        var catRepo = Fakes.proxy(CategoriaGastoRepository.class, new Repo()
                .on("findById", a -> a[0].equals(1) || a[0].equals(2) ? Optional.of(new CategoriaGasto()) : Optional.empty())
                .on("findAll", a -> {
                    CategoriaGasto c1 = new CategoriaGasto(); c1.setId(1); c1.setNombre("Arrendamiento");
                    CategoriaGasto c2 = new CategoriaGasto(); c2.setId(2); c2.setNombre("Transporte");
                    return List.of(c1, c2);
                }));
        List<CentroCosto> cs = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            CentroCosto c = new CentroCosto();
            c.setId(i); c.setNombre(i == 1 ? "Grupo Élite" : i == 2 ? "Administración" : "Viejo"); c.setActivo(i != 3);
            cs.add(c);
        }
        var centroRepo = Fakes.proxy(CentroCostoRepository.class, new Repo()
                .on("findById", a -> cs.stream().filter(c -> c.getId().equals(a[0])).findFirst()).on("findAll", a -> cs));
        var oblRepo = Fakes.proxy(ObligacionRepository.class, new Repo().on("realPorCategoria", a -> realCat));
        var distRepo = Fakes.proxy(DistribucionCostoRepository.class, new Repo().on("realPorCategoriaYCentro", a -> realDet));
        s = new PresupuestoService(presRepo, catRepo, centroRepo, oblRepo, distRepo, new AuditoriaService());
    }

    @Test
    void guardarCreaActualizaYQuitaConCero() {
        s.guardar("2026-03", 1, null, b("1000000"));
        s.guardar("2026-03", 1, null, b("1200000.555"));
        assertEquals(1, filas.size(), "misma categoria y mes: se actualiza, no se duplica");
        assertEquals(0, b("1200000.56").compareTo(filas.get(0).getMonto()));
        s.guardar("2026-03", 1, 1, b("300000"));
        assertEquals(2, filas.size(), "con centro es otra linea");
        assertNull(s.guardar("2026-03", 1, null, BigDecimal.ZERO));
        assertEquals(1, filas.size());
        assertDoesNotThrow(() -> s.guardar("2026-03", 2, null, BigDecimal.ZERO), "quitar lo que no existe no falla");
    }

    @Test
    void validaPeriodoCategoriaCentroYMonto() {
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-13", 1, null, b("1")));
        assertThrows(IllegalArgumentException.class, () -> s.guardar("26-01", 1, null, b("1")));
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-01", 99, null, b("1")));
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-01", 1, 99, b("1")));
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-01", 1, 3, b("1")), "centro inactivo");
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-01", 1, null, b("-1")));
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-01", 1, null, null));
        assertThrows(IllegalArgumentException.class, () -> s.guardar("2026-01", 1, null, b("99999999999999")));
    }

    @Test
    void copiarAlRestoDelAnioRespetaLoYaPresupuestado() {
        s.guardar("2026-10", 1, null, b("500"));
        s.guardar("2026-10", 2, 1, b("200"));
        s.guardar("2026-11", 1, null, b("999"));
        assertEquals(3, s.copiarAlRestoDelAnio("2026-10", false), "nov: 1 (la otra ya existia), dic: 2");
        assertEquals(0, b("999").compareTo(filas.stream().filter(p -> p.getPeriodo().equals("2026-11") && p.getCategoriaId() == 1).findFirst().get().getMonto()));
        assertEquals(2, filas.stream().filter(p -> p.getPeriodo().equals("2026-12")).count());
        assertEquals(2, s.copiarAlRestoDelAnio("2026-11", true), "dic: sobrescribe las 2 lineas de nov");
        assertThrows(IllegalArgumentException.class, () -> s.copiarAlRestoDelAnio("2026-05", false), "mes vacio");
        assertEquals(0, s.copiarAlRestoDelAnio("2026-12", false), "diciembre no tiene meses despues");
    }

    @Test
    void comparaPorCategoriaConAlertaYSinPresupuesto() {
        s.guardar("2026-03", 1, null, b("1000"));
        s.guardar("2026-04", 1, null, b("1000"));
        s.guardar("2026-03", 2, null, b("500"));
        realCat.add(cat(1, "2300")); realCat.add(cat(2, "100")); realCat.add(cat(null, "50")); realCat.add(cat(77, "10"));
        var r = s.comparar("2026-03", "2026-04");
        var arr = r.categorias().stream().filter(c -> c.categoriaId() != null && c.categoriaId() == 1).findFirst().get();
        assertEquals(0, b("2000").compareTo(arr.presupuesto()), "suma de los dos meses");
        assertEquals(0, b("300").compareTo(arr.desviacion()));
        assertEquals(0, b("15.0").compareTo(arr.desviacionPct()));
        assertTrue(arr.alerta());
        var trans = r.categorias().stream().filter(c -> c.categoriaId() != null && c.categoriaId() == 2).findFirst().get();
        assertFalse(trans.alerta(), "100 de 500: dentro del presupuesto");
        var sin = r.categorias().stream().filter(c -> c.categoriaId() == null).findFirst().get();
        assertTrue(sin.sinPresupuesto());
        assertTrue(sin.alerta(), "gasto sin presupuesto pasa de 0");
        assertNull(sin.desviacionPct());
        assertEquals(0, b("2500").compareTo(r.totalPresupuesto()));
        assertEquals(0, b("2460").compareTo(r.totalReal()));
        assertFalse(r.alerta());
        assertEquals(arr.categoriaId(), r.categorias().get(0).categoriaId(), "primero la mayor desviacion");
    }

    @Test
    void detalleUsaElRepartoPorCentroYMuestraLoSinAsignar() {
        s.guardar("2026-03", 1, null, b("1000"));      // sin centro: no aparece en el detalle
        s.guardar("2026-03", 1, 1, b("400"));
        s.guardar("2026-03", 1, 2, b("100"));
        realCat.add(cat(1, "900"));
        realDet.add(det(1, 1, "500")); realDet.add(det(1, 2, "100"));   // 300 sin repartir
        var r = s.comparar("2026-03", null);
        assertEquals("2026-03", r.hasta(), "hasta vacio = el mismo mes");
        var elite = r.detalle().stream().filter(f -> "Grupo Élite".equals(f.centro())).findFirst().get();
        assertEquals(0, b("100").compareTo(elite.desviacion()));
        assertTrue(elite.alerta());
        var admin = r.detalle().stream().filter(f -> "Administración".equals(f.centro())).findFirst().get();
        assertFalse(admin.alerta(), "justo en el presupuesto no es alerta");
        var sinAsignar = r.detalle().stream().filter(f -> f.centroId() == null).findFirst().get();
        assertEquals(0, b("300").compareTo(sinAsignar.real()));
        assertTrue(sinAsignar.sinPresupuesto());
        assertEquals(3, r.detalle().size());
        // la fila por categoria usa TODAS las lineas
        assertEquals(0, b("1500").compareTo(r.categorias().get(0).presupuesto()));
    }

    @Test
    void validaElRangoDeMeses() {
        assertThrows(IllegalArgumentException.class, () -> s.comparar("2026-05", "2026-04"));
        assertThrows(IllegalArgumentException.class, () -> s.comparar("2024-01", "2026-03"), "mas de 24 meses");
        assertThrows(IllegalArgumentException.class, () -> s.comparar("mayo", null));
        assertDoesNotThrow(() -> s.comparar("2026-01", "2026-12"));
    }

    @Test
    void listarAnioSoloDevuelveEseAnio() {
        s.guardar("2025-12", 1, null, b("1"));
        s.guardar("2026-01", 1, null, b("2"));
        s.guardar("2026-12", 2, 1, b("3"));
        var l = s.listarAnio(2026);
        assertEquals(2, l.size());
        assertEquals(1, l.get(1).centroId());
        assertNull(l.get(0).centroId(), "sin centro se expone como null");
    }
}
