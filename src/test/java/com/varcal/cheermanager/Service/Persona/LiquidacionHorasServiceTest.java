package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.HoraEntrenador;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Models.Personas.VinculoPersonal;
import com.varcal.cheermanager.Service.Costos.CentroCostoService;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.Service.Gastos.GastoService;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.HoraEntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.VinculoPersonalRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** F3 3.2: pago de horas como obligacion. Entrenador 1; terceros 11 y 13 (contratistas). */
class LiquidacionHorasServiceTest {
    static final LocalDate HOY = LocalDate.of(2026, 12, 6);
    List<HoraEntrenador> horas;
    List<VinculoPersonal> vinculos;
    List<GastoService.ObligacionRequest> gastosCreados;
    VinculoPersonalService vs;
    LiquidacionHorasService s;
    int seqHora, seqGasto;

    static LocalDate d(String v) { return LocalDate.parse(v); }
    static BigDecimal b(String v) { return new BigDecimal(v); }

    void hora(String fecha, String hrs, Integer grupo) {
        var h = new HoraEntrenador();
        h.setId(++seqHora); h.setEntrenadorId(1); h.setFecha(d(fecha)); h.setHoras(b(hrs)); h.setGrupoId(grupo);
        horas.add(h);
    }

    void vinculo(String desde, String hasta, String valor, String unidad, Integer tercero) {
        vs.crear(new VinculoPersonalService.Solicitud(1, null, "PRESTACION_SERVICIOS", d(desde), hasta == null ? null : d(hasta), b(valor), unidad, null, null));
        var v = vinculos.get(vinculos.size() - 1);
        v.setTerceroId(tercero); // el tercero se prueba en 3.1; aqui se fija directo
    }

    @BeforeEach
    void preparar() {
        horas = new ArrayList<>(); vinculos = new ArrayList<>(); gastosCreados = new ArrayList<>(); seqHora = 0; seqGasto = 100;
        var vRepo = Fakes.proxy(VinculoPersonalRepository.class, new Repo()
                .on("save", a -> { var v = (VinculoPersonal) a[0]; if (v.getId() == null) { v.setId(vinculos.size() + 1); vinculos.add(v); } return v; })
                .on("findById", a -> vinculos.stream().filter(v -> v.getId().equals(a[0])).findFirst())
                .on("findByEntrenadorIdOrderByVigenteDesdeDesc", a -> vinculos.stream().sorted(Comparator.comparing(VinculoPersonal::getVigenteDesde).reversed()).toList()));
        Persona p = new Persona(); p.setNombre("Ana"); p.setApellidos("Pérez");
        Entrenador e = new Entrenador(); e.setId(1); e.setPersona(p);
        var entRepo = Fakes.proxy(EntrenadorRepository.class, new Repo().on("findById", a -> a[0].equals(1) ? Optional.of(e) : Optional.empty()));
        var terRepo = Fakes.proxy(TerceroRepository.class, new Repo().on("findById", a -> {
            Tercero t = new Tercero(); t.setId((Integer) a[0]); t.setNombre("Tercero " + a[0]); t.setClase("CONTRATISTA"); t.setActivo(true);
            return Optional.of(t);
        }));
        vs = new VinculoPersonalService(vRepo, entRepo, terRepo, new AuditoriaService()) {
            @Override protected LocalDate hoy() { return HOY; }
        };
        var hRepo = Fakes.proxy(HoraEntrenadorRepository.class, new Repo()
                .on("findByEntrenadorIdAndFechaBetweenAndObligacionIdIsNullOrderByFechaAscIdAsc", a -> libres(a))
                .on("libresParaLiquidar", a -> libres(a))
                .on("save", a -> a[0]));
        s = new LiquidacionHorasService(hRepo, entRepo, terRepo, null, vs, null, null, new AuditoriaService()) {
            @Override protected LocalDate hoy() { return HOY; }
            @Override protected Integer centroDe(Integer grupoId) { return grupoId == null ? 1 : 100 + grupoId; }
            @Override protected GastoService.ObligacionDTO crearGasto(GastoService.ObligacionRequest req) {
                gastosCreados.add(req);
                return dto(++seqGasto, req);
            }
        };
    }

    List<HoraEntrenador> libres(Object[] a) {
        return horas.stream().filter(h -> h.getEntrenadorId().equals(a[0]) && h.getObligacionId() == null
                && !h.getFecha().isBefore((LocalDate) a[1]) && !h.getFecha().isAfter((LocalDate) a[2]))
                .sorted(Comparator.comparing(HoraEntrenador::getFecha)).toList();
    }

    static GastoService.ObligacionDTO dto(int id, GastoService.ObligacionRequest r) {
        return new GastoService.ObligacionDTO(id, r.terceroId(), null, null, null, r.concepto(), r.fechaEmision(), r.fechaVencimiento(),
                r.subtotal(), r.iva(), r.retenciones(), r.subtotal(), r.tipoSoporte(), r.numeroSoporte(), null, BigDecimal.ZERO, r.subtotal(),
                "PENDIENTE", null, false, null, null, null, "APROBADA");
    }

    LiquidacionHorasService.Solicitud sol(String desde, String hasta) {
        return new LiquidacionHorasService.Solicitud(1, d(desde), d(hasta), null, null, null);
    }

    @Test
    void liquidaHorasConElValorDelVinculoVigente() {
        vinculo("2026-01-01", null, "30000", "HORA", 11);
        hora("2026-11-03", "1.50", 5); hora("2026-11-04", "2.00", 5); hora("2026-11-05", "1.00", null);
        var r = s.liquidar(sol("2026-11-01", "2026-11-30"));
        assertEquals(1, r.gastos().size());
        assertEquals(b("4.50"), r.horas());
        assertEquals(b("135000.00"), r.total());
        var g = gastosCreados.get(0);
        assertEquals(11, g.terceroId());
        assertEquals(b("135000.00"), g.subtotal());
        assertEquals(HOY, g.fechaEmision());
        assertEquals("CUENTA_COBRO", g.tipoSoporte());
        assertTrue(g.concepto().contains("Ana Pérez"));
        // reparto por grupo: grupo 5 -> centro 105 (105000), sin grupo -> centro 1 (30000); suma = total
        assertEquals(2, g.reparto().size());
        assertEquals(b("105000.00"), g.reparto().stream().filter(l -> l.centroId() == 105).findFirst().get().valor());
        assertEquals(b("30000.00"), g.reparto().stream().filter(l -> l.centroId() == 1).findFirst().get().valor());
        assertTrue(g.reparto().stream().allMatch(l -> l.porcentaje() == null));
        // las horas quedan marcadas con el gasto, el valor y el vinculo
        assertTrue(horas.stream().allMatch(h -> h.getObligacionId() == 101 && h.getValorHora().compareTo(b("30000")) == 0 && h.getVinculoId() != null));
    }

    @Test
    void unaHoraNoSePagaDosVeces() {
        vinculo("2026-01-01", null, "30000", "HORA", 11);
        hora("2026-11-03", "2.00", null);
        s.liquidar(sol("2026-11-01", "2026-11-30"));
        assertThrows(IllegalStateException.class, () -> s.liquidar(sol("2026-11-01", "2026-11-30")));
        assertEquals(1, gastosCreados.size());
        // una hora nueva en el mismo rango si se liquida, y solo ella
        hora("2026-11-10", "1.00", null);
        var r = s.liquidar(sol("2026-11-01", "2026-11-30"));
        assertEquals(b("1.00"), r.horas());
        assertEquals(b("30000.00"), r.total());
    }

    @Test
    void cambioDeTarifaValoraCadaHoraConSuVinculo() {
        vinculo("2026-01-01", "2026-11-14", "30000", "HORA", 11);
        vinculo("2026-11-15", null, "35000", "HORA", 11);
        hora("2026-11-10", "1.00", null); hora("2026-11-20", "1.00", null);
        var r = s.liquidar(sol("2026-11-01", "2026-11-30"));
        assertEquals(b("65000.00"), r.total());
        assertEquals(b("30000"), horas.get(0).getValorHora().setScale(0));
        assertEquals(b("35000"), horas.get(1).getValorHora().setScale(0));
    }

    @Test
    void unGastoPorTerceroSiElRangoCruzaVinculos() {
        vinculo("2026-01-01", "2026-11-14", "30000", "HORA", 11);
        vinculo("2026-11-15", null, "30000", "HORA", 13);
        hora("2026-11-10", "1.00", null); hora("2026-11-20", "2.00", null);
        var r = s.liquidar(sol("2026-11-01", "2026-11-30"));
        assertEquals(2, r.gastos().size());
        assertEquals(List.of(11, 13), gastosCreados.stream().map(GastoService.ObligacionRequest::terceroId).toList());
    }

    @Test
    void lasHorasSinVinculoPorHoraNiTerceroQuedanFueraConSuMotivo() {
        vinculo("2026-01-01", "2026-11-09", "30000", "HORA", 11);   // cubre dia 5
        vinculo("2026-11-10", "2026-11-19", "2000000", "MES", 11);   // mensual: no por horas
        vinculo("2026-11-20", "2026-11-25", "30000", "HORA", null);  // sin tercero
        hora("2026-11-05", "1.00", null); hora("2026-11-12", "1.00", null); hora("2026-11-22", "1.00", null); hora("2026-11-28", "1.00", null);
        var v = s.vistaPrevia(1, d("2026-11-01"), d("2026-11-30"));
        assertEquals(b("1.00"), v.horasLiquidables());
        assertEquals(b("3.00"), v.horasExcluidas());
        assertEquals(b("30000.00"), v.total());
        assertTrue(v.lineas().get(1).motivo().contains("mes"));
        assertTrue(v.lineas().get(2).motivo().contains("tercero"));
        assertTrue(v.lineas().get(3).motivo().contains("Sin vínculo"));
        var r = s.liquidar(sol("2026-11-01", "2026-11-30"));
        assertEquals(b("1.00"), r.horas());
        // solo la liquidada queda marcada; las demas siguen libres
        assertEquals(1, horas.stream().filter(h -> h.getObligacionId() != null).count());
    }

    @Test
    void sinNadaQueLiquidarFalla() {
        vinculo("2026-01-01", null, "30000", "HORA", 11);
        assertThrows(IllegalStateException.class, () -> s.liquidar(sol("2026-11-01", "2026-11-30")));
        assertTrue(gastosCreados.isEmpty());
    }

    @Test
    void vistaPreviaNoMarcaNada() {
        vinculo("2026-01-01", null, "30000", "HORA", 11);
        hora("2026-11-03", "2.00", null);
        var v = s.vistaPrevia(1, d("2026-11-01"), d("2026-11-30"));
        assertEquals(1, v.gastos().size());
        assertEquals("Tercero 11", v.gastos().get(0).tercero());
        assertTrue(horas.get(0).getObligacionId() == null);
        assertTrue(gastosCreados.isEmpty());
    }

    @Test
    void validaEntradas() {
        assertThrows(IllegalArgumentException.class, () -> s.vistaPrevia(9, d("2026-11-01"), d("2026-11-30")));
        assertThrows(IllegalArgumentException.class, () -> s.vistaPrevia(1, d("2026-11-30"), d("2026-11-01")));
        assertThrows(IllegalArgumentException.class, () -> s.vistaPrevia(1, d("2024-01-01"), d("2026-11-30")));
        assertThrows(IllegalArgumentException.class, () -> s.liquidar(new LiquidacionHorasService.Solicitud(1, d("2026-11-01"), d("2026-11-30"), "FACTURA_ELECTRONICA", null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.liquidar(sol("2026-12-01", "2026-12-20"))); // futuro
    }
}
