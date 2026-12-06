package com.varcal.cheermanager.Service.Costos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaRequest;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.testsupport.CentrosFalsos;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.PeriodosFalsos;

/** F2 2.2: centro de costo de cada factura, con foto fija. Deportista 10 (persona 100) y externo persona 200. */
class CostoFacturaServiceTest {
    CentrosFalsos c;
    PeriodosFalsos periodos;
    List<DeportistaPerteneceGrupo> membresias;
    List<Factura> facturas;
    CostoFacturaService s;

    static GrupoEntrenamiento grupo(int id) {
        GrupoEntrenamiento g = new GrupoEntrenamiento();
        g.setId(id);
        g.setNombre("Grupo " + id);
        return g;
    }

    DeportistaPerteneceGrupo membresia(int grupoId, LocalDate inicio, LocalDate fin) {
        DeportistaPerteneceGrupo m = new DeportistaPerteneceGrupo();
        m.setGrupo(grupo(grupoId));
        Deportista d = new Deportista();
        d.setId(10);
        m.setDeportista(d);
        m.setFechaInicio(inicio);
        m.setFechaFin(fin);
        membresias.add(m);
        return m;
    }

    Factura factura(int id, int personaId, String concepto, LocalDate emision, String total, Integer eventoId) {
        Factura f = new Factura();
        f.setId(id);
        Persona p = new Persona();
        p.setId(personaId);
        f.setPersona(p);
        f.setConcepto(concepto);
        f.setFechaEmision(emision);
        f.setTotal(new BigDecimal(total));
        f.setEventoId(eventoId);
        facturas.add(f);
        return f;
    }

    @BeforeEach
    void preparar() {
        c = new CentrosFalsos();
        periodos = new PeriodosFalsos();
        membresias = new ArrayList<>();
        facturas = new ArrayList<>();
        var depRepo = Fakes.proxy(DeportistaRepository.class, new Repo().on("findByPersonaId", a -> {
            if (!a[0].equals(100)) return Optional.empty();
            Deportista d = new Deportista();
            d.setId(10);
            return Optional.of(d);
        }));
        var memRepo = Fakes.proxy(DeportistaPerteneceGrupoRepository.class, new Repo().on("vigentesEn", a -> {
            LocalDate fecha = (LocalDate) a[1];
            return membresias.stream().filter(m -> m.getDeportista().getId().equals(a[0]) && !m.getFechaInicio().isAfter(fecha)
                    && (m.getFechaFin() == null || m.getFechaFin().isAfter(fecha))).toList();
        }));
        var facRepo = Fakes.proxy(FacturaRepository.class, new Repo()
                .on("findById", a -> facturas.stream().filter(f -> f.getId().equals(a[0])).findFirst()));
        s = new CostoFacturaService(c.servicio, depRepo, memRepo, c.eventoRepo, facRepo, periodos.servicio);
    }

    @Test
    void laMensualidadVaAlGrupoQueTeniaElDiaDeLaEmision() {
        membresia(1, LocalDate.of(2026, 1, 1), null);
        Factura f = factura(1, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "100000", null);
        s.asignarAlEmitir(f);
        var r = s.reparto(1);
        assertEquals(1, r.lineas().size());
        assertEquals("Grupo 1", r.lineas().get(0).centroNombre());
        assertEquals(0, new BigDecimal("100000").compareTo(r.lineas().get(0).valor()));
        assertEquals(0, r.sinAsignar().signum());
    }

    @Test
    void cambiarDeGrupoNoAlteraLoYaFacturado() {
        DeportistaPerteneceGrupo a = membresia(1, LocalDate.of(2026, 1, 1), null);
        Factura vieja = factura(1, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "100000", null);
        s.asignarAlEmitir(vieja);
        // en abril pasa del grupo 1 al grupo 2
        a.setFechaFin(LocalDate.of(2026, 4, 1));
        membresia(2, LocalDate.of(2026, 4, 1), null);
        Factura nueva = factura(2, 100, "MENSUALIDAD", LocalDate.of(2026, 4, 1), "100000", null);
        s.asignarAlEmitir(nueva);
        assertEquals("Grupo 1", s.reparto(1).lineas().get(0).centroNombre(), "marzo sigue en el grupo 1");
        assertEquals("Grupo 2", s.reparto(2).lineas().get(0).centroNombre(), "abril ya es del grupo 2");
    }

    @Test
    void unaFacturaRetroactivaUsaElGrupoDeESaFecha() {
        DeportistaPerteneceGrupo a = membresia(1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 1));
        membresia(2, LocalDate.of(2026, 4, 1), null);
        Factura retro = factura(3, 100, "MENSUALIDAD", LocalDate.of(2026, 2, 2), "50000", null);
        s.asignarAlEmitir(retro);
        assertEquals("Grupo 1", s.reparto(3).lineas().get(0).centroNombre());
        assertNotNull(a);
    }

    @Test
    void enVariosGruposSeRepartePorIgualYSumaElTotal() {
        membresia(1, LocalDate.of(2026, 1, 1), null);
        membresia(2, LocalDate.of(2026, 1, 1), null);
        Factura f = factura(1, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "100001.01", null);
        s.asignarAlEmitir(f);
        var r = s.reparto(1);
        assertEquals(2, r.lineas().size());
        assertEquals(0, new BigDecimal("100").compareTo(r.lineas().stream().map(x -> x.porcentaje()).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertEquals(0, new BigDecimal("100001.01").compareTo(r.lineas().stream().map(x -> x.valor()).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertEquals(0, r.sinAsignar().signum());
    }

    @Test
    void tresPartesSumanCienExacto() {
        Integer a = c.centro("Centro A"), b = c.centro("Centro B"), d = c.centro("Centro C");
        var r = c.servicio.repartirEnPartesIguales("FACTURA", 9, new BigDecimal("100.00"), List.of(a, b, d));
        assertEquals(0, new BigDecimal("100").compareTo(r.lineas().stream().map(x -> x.porcentaje()).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertEquals(0, r.sinAsignar().signum());
    }

    @Test
    void elDiaDeSalidaYaNoCuentaYElDiaDeInicioSi() {
        membresia(1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 2));
        Factura f = factura(1, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "1000", null);
        s.asignarAlEmitir(f);
        assertTrue(s.reparto(1).lineas().isEmpty(), "salio ese dia");
        membresia(2, LocalDate.of(2026, 3, 2), null);
        Factura g = factura(2, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "1000", null);
        s.asignarAlEmitir(g);
        assertEquals("Grupo 2", s.reparto(2).lineas().get(0).centroNombre());
    }

    @Test
    void elCobroDeUnEventoVaAlCentroDelEvento() {
        membresia(1, LocalDate.of(2026, 1, 1), null);
        Factura f = factura(1, 100, "EVENTO", LocalDate.of(2026, 3, 2), "80000", 1);
        s.asignarAlEmitir(f);
        var r = s.reparto(1);
        assertEquals(1, r.lineas().size());
        assertEquals("Nacional", r.lineas().get(0).centroNombre());
        s.asignarAlEmitir(factura(2, 100, "EVENTO", LocalDate.of(2026, 3, 3), "80000", 1));
        assertEquals(1, c.centros.stream().filter(x -> "EVENTO".equals(x.getTipo())).count(), "el centro del evento se crea una sola vez");
    }

    @Test
    void laVentaDeTiendaVaAAdministracion() {
        Factura f = factura(1, 200, "TIENDA", LocalDate.of(2026, 3, 2), "30000", null);
        s.asignarAlEmitir(f);
        assertEquals("Administración", s.reparto(1).lineas().get(0).centroNombre());
    }

    @Test
    void sinDatoQuedaSinAsignarYNoFalla() {
        assertDoesNotThrow(() -> s.asignarAlEmitir(factura(1, 200, "OTRO", LocalDate.of(2026, 3, 2), "1000", null)));
        assertDoesNotThrow(() -> s.asignarAlEmitir(factura(2, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "1000", null)));
        var r = s.reparto(2);
        assertTrue(r.lineas().isEmpty());
        assertEquals(0, new BigDecimal("1000").compareTo(r.sinAsignar()));
    }

    @Test
    void elGrupoNoQuedaDuplicadoComoCentro() {
        membresia(1, LocalDate.of(2026, 1, 1), null);
        s.asignarAlEmitir(factura(1, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "1000", null));
        s.asignarAlEmitir(factura(2, 100, "MENSUALIDAD", LocalDate.of(2026, 4, 1), "1000", null));
        assertEquals(1, c.centros.stream().filter(x -> "GRUPO".equals(x.getTipo())).count());
    }

    @Test
    void correccionManualRespetaMesEntregadoYAnuladas() {
        membresia(1, LocalDate.of(2026, 1, 1), null);
        Factura f = factura(1, 100, "MENSUALIDAD", LocalDate.of(2026, 3, 2), "1000", null);
        s.asignarAlEmitir(f);
        Integer otro = c.centro("Centro Z");
        var r = s.repartir(1, List.of(new LineaRequest(otro, new BigDecimal("100"), null)));
        assertEquals("Centro Z", r.lineas().get(0).centroNombre());
        // sin lineas: queda sin asignar
        assertTrue(s.repartir(1, List.of()).lineas().isEmpty());
        // mes entregado
        periodos.entregado("2026-03");
        assertThrows(IllegalArgumentException.class, () -> s.repartir(1, List.of(new LineaRequest(otro, new BigDecimal("100"), null))));
        // anulada
        Factura an = factura(2, 100, "MENSUALIDAD", LocalDate.of(2026, 5, 4), "1000", null);
        an.setAnulada(Boolean.TRUE);
        assertThrows(IllegalArgumentException.class, () -> s.repartir(2, List.of()));
        assertThrows(IllegalArgumentException.class, () -> s.repartir(99, List.of()));
    }

    @Test
    void siElTotalCambiaElRepartoSeRecalculaConLosMismosPorcentajes() {
        membresia(1, LocalDate.of(2026, 1, 1), null);
        membresia(2, LocalDate.of(2026, 1, 1), null);
        Factura f = factura(1, 100, "INSCRIPCION", LocalDate.of(2026, 3, 2), "1000", null);
        s.asignarAlEmitir(f);
        f.setTotal(new BigDecimal("1500"));
        s.totalCambiado(f);
        var r = s.reparto(1);
        assertEquals(0, new BigDecimal("1500").compareTo(r.lineas().stream().map(x -> x.valor()).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }
}
