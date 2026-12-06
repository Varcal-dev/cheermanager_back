package com.varcal.cheermanager.Service.Costos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Org_dep.Temporada;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.repository.Costos.CentroCostoRepository;
import com.varcal.cheermanager.repository.Costos.DistribucionCostoRepository;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.TemporadaRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** F2 2.3: costo y margen. Los repositorios devuelven agregados ya filtrados (anuladas y rango los aplica la consulta). */
class CostoMargenServiceTest {
    List<Object[]> ingresoCentro, costoCentro, ingresoPersona;
    BigDecimal totalIngreso, totalCosto, recaudado;
    List<DeportistaPerteneceGrupo> miembros;
    LocalDate[] rango = new LocalDate[2];
    CostoMargenService s;

    static CentroCosto centro(int id, String nombre, String tipo, Integer grupoId) {
        CentroCosto c = new CentroCosto();
        c.setId(id); c.setNombre(nombre); c.setTipo(tipo); c.setGrupoId(grupoId);
        return c;
    }

    static Deportista dep(int id, int personaId, String nombre) {
        Deportista d = new Deportista();
        d.setId(id);
        Persona p = new Persona();
        p.setId(personaId); p.setNombre(nombre); p.setApellidos("X");
        d.setPersona(p);
        return d;
    }

    DeportistaPerteneceGrupo miembro(int grupoId, Deportista d) {
        DeportistaPerteneceGrupo m = new DeportistaPerteneceGrupo();
        GrupoEntrenamiento g = new GrupoEntrenamiento();
        g.setId(grupoId);
        m.setGrupo(g); m.setDeportista(d); m.setFechaInicio(LocalDate.of(2026, 1, 1));
        miembros.add(m);
        return m;
    }

    static Object[] fila(int centro, String v) { return new Object[] { centro, new BigDecimal(v) }; }

    @BeforeEach
    void preparar() {
        ingresoCentro = new ArrayList<>(); costoCentro = new ArrayList<>(); ingresoPersona = new ArrayList<>(); miembros = new ArrayList<>();
        totalIngreso = BigDecimal.ZERO; totalCosto = BigDecimal.ZERO; recaudado = BigDecimal.ZERO;
        var distRepo = Fakes.proxy(DistribucionCostoRepository.class, new Repo()
                .on("ingresoPorCentro", a -> { rango[0] = (LocalDate) a[0]; rango[1] = (LocalDate) a[1]; return ingresoCentro; })
                .on("costoPorCentro", a -> costoCentro));
        var centroRepo = Fakes.proxy(CentroCostoRepository.class, new Repo().on("findAll", a -> List.of(
                centro(1, "Administración", "ADMINISTRACION", null), centro(2, "Grupo 1", "GRUPO", 1), centro(3, "Grupo 2", "GRUPO", 2))));
        var facRepo = Fakes.proxy(FacturaRepository.class, new Repo()
                .on("totalFacturado", a -> totalIngreso).on("facturadoPorPersona", a -> ingresoPersona));
        var pagoRepo = Fakes.proxy(PagoRepository.class, new Repo().on("recaudadoDeFacturasEmitidas", a -> recaudado));
        var oblRepo = Fakes.proxy(ObligacionRepository.class, new Repo().on("totalEmitido", a -> totalCosto));
        var memRepo = Fakes.proxy(DeportistaPerteneceGrupoRepository.class, new Repo().on("solapadasConRango", a -> miembros));
        var depRepo = Fakes.proxy(DeportistaRepository.class, new Repo().on("findAll", a -> List.of(dep(10, 100, "Ana"), dep(11, 101, "Beto"), dep(12, 102, "Cata"))));
        var tempRepo = Fakes.proxy(TemporadaRepository.class, new Repo().on("findById", a -> {
            if (!a[0].equals(1)) return Optional.empty();
            Temporada t = new Temporada();
            t.setId(1); t.setNombre("2026"); t.setFechaInicio(LocalDate.of(2026, 1, 1)); t.setFechaFin(LocalDate.of(2026, 12, 31));
            return Optional.of(t);
        }));
        s = new CostoMargenService(distRepo, centroRepo, facRepo, pagoRepo, oblRepo, memRepo, depRepo, tempRepo);
    }

    private static BigDecimal suma(List<BigDecimal> v) { return v.stream().reduce(BigDecimal.ZERO, BigDecimal::add); }

    @Test
    void lasLineasMasLoSinAsignarSumanElTotal() {
        totalIngreso = new BigDecimal("200000"); totalCosto = new BigDecimal("90000.50");
        ingresoCentro.add(fila(2, "100000")); ingresoCentro.add(fila(3, "60000"));      // 40000 sin reparto
        costoCentro.add(fila(2, "50000.25")); costoCentro.add(fila(1, "20000.00"));      // 20000.25 sin repartir
        var r = s.informe(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        assertEquals(0, new BigDecimal("40000").compareTo(r.ingresoSinAsignar()));
        assertEquals(0, new BigDecimal("20000.25").compareTo(r.costoSinAsignar()));
        assertEquals(0, r.totalIngreso().compareTo(suma(r.centros().stream().map(CostoMargenService.LineaCentro::ingreso).toList()).add(r.ingresoSinAsignar())));
        assertEquals(0, r.totalCosto().compareTo(suma(r.centros().stream().map(CostoMargenService.LineaCentro::costo).toList()).add(r.costoSinAsignar())));
        assertEquals(0, new BigDecimal("109999.50").compareTo(r.margenTotal()));
    }

    @Test
    void margenYPorcentajePorCentro() {
        totalIngreso = new BigDecimal("100000"); totalCosto = new BigDecimal("40000");
        ingresoCentro.add(fila(2, "100000")); costoCentro.add(fila(2, "40000")); costoCentro.add(fila(1, "0"));
        var r = s.informe(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        var g = r.centros().stream().filter(c -> c.centroId() == 2).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("60000").compareTo(g.margen()));
        assertEquals(0, new BigDecimal("60.0").compareTo(g.margenPct()));
        var admin = r.centros().stream().filter(c -> c.centroId() == 1).findFirst().orElseThrow();
        assertNull(admin.margenPct(), "sin ingreso no hay porcentaje");
    }

    @Test
    void elCostoDelGrupoSeDivideEnPartesIgualesEntreSusMiembros() {
        totalIngreso = new BigDecimal("150000"); totalCosto = new BigDecimal("100100.00");
        costoCentro.add(fila(2, "100.01")); costoCentro.add(fila(1, "99999.99")); // admin 99999.99
        ingresoPersona.add(new Object[] { 100, new BigDecimal("100000") }); ingresoPersona.add(new Object[] { 101, new BigDecimal("50000") });
        miembro(1, dep(10, 100, "Ana")); miembro(1, dep(11, 101, "Beto")); miembro(1, dep(11, 101, "Beto")); // repetido: cuenta una vez
        var r = s.informe(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        assertEquals(2, r.deportistas().size());
        var ana = r.deportistas().stream().filter(d -> d.deportistaId() == 10).findFirst().orElseThrow();
        var beto = r.deportistas().stream().filter(d -> d.deportistaId() == 11).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("100.01").compareTo(ana.costoEstimado().add(beto.costoEstimado())), "el costo del grupo se reparte exacto");
        assertEquals(0, new BigDecimal("50.01").compareTo(ana.costoEstimado()), "el centavo sobrante va al primero");
        assertEquals(List.of("Grupo 1"), ana.grupos());
        assertEquals(0, new BigDecimal("99999.99").compareTo(r.costoNoAtribuidoADeportistas()), "administracion no se reparte a deportistas");
        assertEquals(0, new BigDecimal("99949.99").compareTo(ana.margenEstimado()));
    }

    @Test
    void unDeportistaEnDosGruposAcumulaAmbosCostos() {
        totalCosto = new BigDecimal("300");
        costoCentro.add(fila(2, "100")); costoCentro.add(fila(3, "200"));
        var ana = dep(10, 100, "Ana");
        miembro(1, ana); miembro(2, ana); miembro(2, dep(12, 102, "Cata"));
        var r = s.informe(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        var a = r.deportistas().stream().filter(d -> d.deportistaId() == 10).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("200").compareTo(a.costoEstimado())); // 100 + 100
        assertEquals(List.of("Grupo 1", "Grupo 2"), a.grupos());
        assertEquals(0, r.costoNoAtribuidoADeportistas().signum());
    }

    @Test
    void ingresoDeUnaPersonaQueNoEsDeportistaNoApareceEnLaListaPeroSiEnElTotal() {
        totalIngreso = new BigDecimal("500");
        ingresoPersona.add(new Object[] { 999, new BigDecimal("500") });
        var r = s.informe(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        assertTrue(r.deportistas().isEmpty());
        assertEquals(0, new BigDecimal("500").compareTo(r.ingresoSinAsignar()));
    }

    @Test
    void laTemporadaFijaElRangoYSeValidanLasFechas() {
        var r = s.informe(1, null, null);
        assertEquals("2026", r.temporadaNombre());
        assertEquals(LocalDate.of(2026, 1, 1), rango[0]);
        assertEquals(LocalDate.of(2026, 12, 31), rango[1]);
        assertThrows(IllegalArgumentException.class, () -> s.informe(99, null, null));
        assertThrows(IllegalArgumentException.class, () -> s.informe(null, null, null));
        assertThrows(IllegalArgumentException.class, () -> s.informe(null, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 4, 1)));
        assertThrows(IllegalArgumentException.class, () -> s.informe(null, LocalDate.of(2010, 1, 1), LocalDate.of(2026, 4, 1)));
    }

    @Test
    void elRecaudadoSeMuestraAparte() {
        totalIngreso = new BigDecimal("1000"); recaudado = new BigDecimal("400");
        var r = s.informe(null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        assertEquals(0, new BigDecimal("400").compareTo(r.recaudado()));
        assertEquals(0, new BigDecimal("1000").compareTo(r.totalIngreso()));
    }
}
