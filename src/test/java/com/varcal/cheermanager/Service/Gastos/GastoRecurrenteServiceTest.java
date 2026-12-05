package com.varcal.cheermanager.Service.Gastos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.GastoRecurrente;
import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.Gastos.GastoRecurrenteService.RecurrenteRequest;
import com.varcal.cheermanager.repository.Gastos.*;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

class GastoRecurrenteServiceTest {
    final List<GastoRecurrente> plantillas = new ArrayList<>();
    final List<Obligacion> obls = new ArrayList<>();
    final List<Tercero> terceros = new ArrayList<>();
    final List<CategoriaGasto> cats = new ArrayList<>();
    int seq = 1;
    final com.varcal.cheermanager.testsupport.PeriodosFalsos periodos = new com.varcal.cheermanager.testsupport.PeriodosFalsos();
    final com.varcal.cheermanager.testsupport.CentrosFalsos centros = new com.varcal.cheermanager.testsupport.CentrosFalsos();
    GastoRecurrenteService s;
    GastosRecurrentesJob job;

    @BeforeEach
    void preparar() {
        var recRepo = Fakes.proxy(GastoRecurrenteRepository.class, new Repo()
                .on("save", a -> { GastoRecurrente r = (GastoRecurrente) a[0]; if (r.getId() == null) { r.setId(seq++); plantillas.add(r); } return r; })
                .on("findById", a -> plantillas.stream().filter(r -> r.getId().equals(a[0])).findFirst())
                .on("findAllByOrderByIdDesc", a -> new ArrayList<>(plantillas))
                .on("findByActivaTrue", a -> plantillas.stream().filter(GastoRecurrente::getActiva).toList()));
        // Simula la clave unica (recurrente, periodo) de la base de datos
        var oblRepo = Fakes.proxy(ObligacionRepository.class, new Repo()
                .on("saveAndFlush", a -> {
                    Obligacion o = (Obligacion) a[0];
                    if (o.getRecurrenteId() != null && obls.stream().anyMatch(x -> o.getRecurrenteId().equals(x.getRecurrenteId()) && o.getPeriodo().equals(x.getPeriodo()))) {
                        throw new DataIntegrityViolationException("uk_obligacion_recurrente_periodo");
                    }
                    o.setId(seq++);
                    obls.add(o);
                    return o;
                })
                .on("existsByRecurrenteIdAndPeriodo", a -> obls.stream().anyMatch(x -> a[0].equals(x.getRecurrenteId()) && a[1].equals(x.getPeriodo())))
                .on("ultimoPeriodo", a -> obls.stream().filter(x -> a[0].equals(x.getRecurrenteId())).map(Obligacion::getPeriodo).max(String::compareTo).orElse(null)));
        var terceroRepo = Fakes.proxy(TerceroRepository.class, new Repo()
                .on("findById", a -> terceros.stream().filter(t -> t.getId().equals(a[0])).findFirst()));
        var catRepo = Fakes.proxy(CategoriaGastoRepository.class, new Repo()
                .on("findById", a -> cats.stream().filter(c -> c.getId().equals(a[0])).findFirst()));
        s = new GastoRecurrenteService(recRepo, oblRepo, terceroRepo, catRepo, periodos.servicio, centros.servicio);
        job = new GastosRecurrentesJob(null, s, true);
        Tercero t = new Tercero();
        t.setId(100);
        t.setNombre("Arriendo SAS");
        t.setActivo(true);
        terceros.add(t);
        CategoriaGasto c = new CategoriaGasto();
        c.setId(200);
        c.setNombre("Arriendo");
        c.setActiva(true);
        cats.add(c);
    }

    RecurrenteRequest req(int cada, int dia, LocalDate desde, LocalDate hasta, boolean aprobacion) {
        return new RecurrenteRequest(100, 200, "Arriendo sede", new BigDecimal("2000000"), new BigDecimal("0"),
                new BigDecimal("80000"), "CUENTA_COBRO", cada, dia, 5, desde, hasta, aprobacion, true);
    }

    @Test
    void causacionAjustaElDiaAlFinDeMesCorto() {
        assertEquals(LocalDate.of(2027, 2, 28), GastoRecurrenteService.causacion(YearMonth.of(2027, 2), 31));
        assertEquals(LocalDate.of(2028, 2, 29), GastoRecurrenteService.causacion(YearMonth.of(2028, 2), 30));
        assertEquals(LocalDate.of(2026, 12, 15), GastoRecurrenteService.causacion(YearMonth.of(2026, 12), 15));
    }

    @Test
    void generaUnaVezYNoDuplicaAlRepetir() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, false));
        assertEquals(1, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertEquals(0, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertEquals(0, s.generar(d.id(), LocalDate.of(2026, 12, 20)));
        assertEquals(1, obls.size());
        var o = obls.get(0);
        assertEquals("2026-12", o.getPeriodo());
        assertEquals(LocalDate.of(2026, 12, 6), o.getFechaVencimiento());
        assertEquals(0, new BigDecimal("1920000").compareTo(o.getTotal()));
        assertEquals(Obligacion.APROBADA, o.getEstadoAprobacion());
        assertTrue(o.getConcepto().endsWith("2026-12"));
    }

    @Test
    void noGeneraAntesDelDiaDelMes() {
        var d = s.crear(req(1, 15, LocalDate.of(2026, 12, 1), null, false));
        assertEquals(0, s.generar(d.id(), LocalDate.of(2026, 12, 14)));
        assertEquals(1, s.generar(d.id(), LocalDate.of(2026, 12, 15)));
    }

    @Test
    void siElServidorEstuvoApagadoSePonenAlDiaLosPeriodosFaltantes() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 9, 1), null, false));
        assertEquals(1, s.generar(d.id(), LocalDate.of(2026, 9, 2)));
        assertEquals(3, s.generar(d.id(), LocalDate.of(2026, 12, 3))); // oct, nov, dic
        assertEquals(List.of("2026-09", "2026-10", "2026-11", "2026-12"), obls.stream().map(Obligacion::getPeriodo).toList());
    }

    @Test
    void elAtrasoMaximoEsDoceAmbiguedadesSinDuplicar() {
        var d = s.crear(req(1, 1, LocalDate.of(2024, 1, 1), null, false));
        assertEquals(12, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertEquals("2026-01", obls.stream().map(Obligacion::getPeriodo).min(String::compareTo).get());
        assertEquals(0, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
    }

    @Test
    void frecuenciasBimestralTrimestralSemestralYAnual() {
        for (int cada : new int[]{2, 3, 6, 12}) {
            obls.clear();
            plantillas.clear();
            var d = s.crear(req(cada, 1, LocalDate.of(2026, 1, 1), null, false));
            s.generar(d.id(), LocalDate.of(2026, 12, 31));
            int esperados = 12 / cada;
            assertEquals(esperados, obls.size(), "cada " + cada);
            assertEquals("2026-01", obls.get(0).getPeriodo());
        }
    }

    @Test
    void respetaElHastaYLaPlantillaInactiva() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 30), false));
        assertEquals(2, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertEquals("2026-11", s.listar().get(0).ultimoPeriodo());
        assertNull(s.listar().get(0).proximoPeriodo());
        obls.clear();
        s.actualizar(d.id(), new RecurrenteRequest(100, 200, "Arriendo sede", new BigDecimal("1000"), null, null, "RECIBO", 1, 1,
                0, LocalDate.of(2026, 10, 1), null, false, false));
        assertEquals(0, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertTrue(s.idsActivos().isEmpty());
    }

    @Test
    void conAprobacionLosGastosNacenPendientes() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, true));
        s.generar(d.id(), LocalDate.of(2026, 12, 3));
        assertEquals(Obligacion.PENDIENTE, obls.get(0).getEstadoAprobacion());
    }

    @Test
    void terceroInactivoImpideGenerarYNoCreaNada() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, false));
        terceros.get(0).setActivo(false);
        assertThrows(IllegalStateException.class, () -> s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertTrue(obls.isEmpty());
    }

    @Test
    void validacionesDeLaPlantilla() {
        LocalDate d = LocalDate.of(2026, 12, 1);
        assertThrows(IllegalArgumentException.class, () -> s.crear(req(4, 1, d, null, false)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(req(1, 0, d, null, false)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(req(1, 32, d, null, false)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(req(1, 1, d, d.minusDays(1), false)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(req(1, 1, null, null, false)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new RecurrenteRequest(100, 200, "Arriendo", new BigDecimal("1000"),
                null, null, "FACTURA_ELECTRONICA", 1, 1, 0, d, null, false, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new RecurrenteRequest(100, 200, "Ar", new BigDecimal("1000"),
                null, null, "RECIBO", 1, 1, 0, d, null, false, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new RecurrenteRequest(999, 200, "Arriendo", new BigDecimal("1000"),
                null, null, "RECIBO", 1, 1, 0, d, null, false, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new RecurrenteRequest(100, 200, "Arriendo", new BigDecimal("1000"),
                null, new BigDecimal("1000"), "RECIBO", 1, 1, 0, d, null, false, true)));
        assertTrue(plantillas.isEmpty());
    }

    @Test
    void elTrabajoProgramadoNoDuplicaUnPeriodoAunqueCorraDosVeces() {
        s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, true));
        var r1 = job.generarClubActual(LocalDate.of(2026, 12, 3));
        var r2 = job.generarClubActual(LocalDate.of(2026, 12, 3));
        assertEquals(1, r1.generadas());
        assertEquals(0, r2.generadas());
        assertEquals(1, obls.size());
    }

    @Test
    void unaPlantillaConProblemasNoFrenaALasDemas() {
        s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, false));
        Tercero otro = new Tercero();
        otro.setId(101);
        otro.setNombre("Otro");
        otro.setActivo(false);
        terceros.add(otro);
        plantillas.get(0).setTerceroId(101); // la primera queda con tercero inactivo
        s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, false));
        var r = job.generarClubActual(LocalDate.of(2026, 12, 3));
        assertEquals(1, r.generadas());
        assertEquals(1, r.errores().size());
    }

    @Test
    void unaCarreraConOtroProcesoNoCuentaComoError() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 12, 1), null, false));
        // Otro proceso ya inserto el periodo pero nuestra comprobacion previa no lo vio
        Obligacion ya = new Obligacion();
        ya.setRecurrenteId(d.id());
        ya.setPeriodo("2026-12");
        obls.add(ya);
        var repoCiego = Fakes.proxy(ObligacionRepository.class, new Repo()
                .on("existsByRecurrenteIdAndPeriodo", a -> false)
                .on("saveAndFlush", a -> { throw new DataIntegrityViolationException("uk"); })
                .on("ultimoPeriodo", a -> null));
        var sCiego = new GastoRecurrenteService(Fakes.proxy(GastoRecurrenteRepository.class, new Repo()
                .on("findById", a -> plantillas.stream().findFirst())
                .on("findByActivaTrue", a -> plantillas)), repoCiego,
                Fakes.proxy(TerceroRepository.class, new Repo().on("findById", a -> terceros.stream().findFirst())),
                Fakes.proxy(CategoriaGastoRepository.class, new Repo()), periodos.servicio, centros.servicio);
        var r = new GastosRecurrentesJob(null, sCiego, true).generarClubActual(LocalDate.of(2026, 12, 3));
        assertEquals(0, r.generadas());
        assertTrue(r.errores().isEmpty());
    }

    @Test
    void unMesEntregadoNoRecibeGastosGeneradosYSePonenAlDiaAlReabrir() {
        var d = s.crear(req(1, 1, LocalDate.of(2026, 10, 1), null, false));
        periodos.entregado("2026-11");
        assertEquals(2, s.generar(d.id(), LocalDate.of(2026, 12, 3))); // octubre y diciembre; noviembre queda quieto
        assertEquals(List.of("2026-10", "2026-12"), obls.stream().map(Obligacion::getPeriodo).sorted().toList());
        periodos.filas.get(0).setEstado("ABIERTO");
        assertEquals(1, s.generar(d.id(), LocalDate.of(2026, 12, 3)));
        assertEquals(3, obls.size());
    }

    @Test
    void elGastoGeneradoHeredaElRepartoDeLaPlantilla() {
        Integer a = centros.centro("Grupo Élite"), b = centros.centro("Administración general");
        var d = s.crear(new RecurrenteRequest(100, 200, "Arriendo sede", new BigDecimal("1000001"), BigDecimal.ZERO, BigDecimal.ZERO, "RECIBO", 1, 1, 0,
                LocalDate.of(2026, 11, 1), null, false, true,
                List.of(new CentroCostoService.LineaRequest(a, new BigDecimal("70"), null), new CentroCostoService.LineaRequest(b, new BigDecimal("30"), null))));
        assertEquals(2, d.reparto().size());
        assertEquals(1, s.generar(d.id(), LocalDate.of(2026, 11, 3)));
        var ds = centros.distribuciones.stream().filter(x -> "OBLIGACION".equals(x.getEntidadTipo())).toList();
        assertEquals(2, ds.size());
        assertEquals(0, new BigDecimal("1000001.00").compareTo(ds.stream().map(x -> x.getValor()).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    @Test
    void cambiarElRepartoDeLaPlantillaNoTocaLosGastosYaGenerados() {
        Integer a = centros.centro("Grupo Élite");
        var d = s.crear(new RecurrenteRequest(100, 200, "Arriendo sede", new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "RECIBO", 1, 1, 0,
                LocalDate.of(2026, 11, 1), null, false, true, List.of(new CentroCostoService.LineaRequest(a, new BigDecimal("100"), null))));
        s.generar(d.id(), LocalDate.of(2026, 11, 3));
        var antes = centros.distribuciones.stream().filter(x -> "OBLIGACION".equals(x.getEntidadTipo())).count();
        s.actualizar(d.id(), new RecurrenteRequest(100, 200, "Arriendo sede", new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "RECIBO", 1, 1, 0,
                LocalDate.of(2026, 11, 1), null, false, true, List.of()));
        assertEquals(0, s.listar().get(0).reparto().size());
        assertEquals(antes, centros.distribuciones.stream().filter(x -> "OBLIGACION".equals(x.getEntidadTipo())).count());
    }
}
