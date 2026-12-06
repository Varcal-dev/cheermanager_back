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
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Models.Personas.VinculoPersonal;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.VinculoPersonalRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** F3 3.1: vinculos del personal. Entrenador 1; terceros 10 EMPLEADO, 11 CONTRATISTA, 12 CONTRATISTA inactivo. */
class VinculoPersonalServiceTest {
    static final LocalDate HOY = LocalDate.of(2026, 12, 6);
    List<VinculoPersonal> filas;
    int seq;
    VinculoPersonalService s;

    static LocalDate d(String v) { return LocalDate.parse(v); }
    static BigDecimal b(String v) { return new BigDecimal(v); }

    static VinculoPersonalService.Solicitud sol(String modalidad, String desde, String hasta, String valor, String unidad, Integer tercero, Boolean cerrar) {
        return new VinculoPersonalService.Solicitud(1, tercero, modalidad, d(desde), hasta == null ? null : d(hasta), b(valor), unidad, null, cerrar);
    }

    @BeforeEach
    void preparar() {
        filas = new ArrayList<>(); seq = 1;
        var repo = Fakes.proxy(VinculoPersonalRepository.class, new Repo()
                .on("save", a -> {
                    VinculoPersonal v = (VinculoPersonal) a[0];
                    if (v.getId() == null) { v.setId(seq++); filas.add(v); }
                    return v;
                })
                .on("findById", a -> filas.stream().filter(v -> v.getId().equals(a[0])).findFirst())
                .on("findAllByOrderByVigenteDesdeDesc", a -> filas.stream().sorted(Comparator.comparing(VinculoPersonal::getVigenteDesde).reversed()).toList())
                .on("findByEntrenadorIdOrderByVigenteDesdeDesc", a -> filas.stream().filter(v -> v.getEntrenadorId().equals(a[0]))
                        .sorted(Comparator.comparing(VinculoPersonal::getVigenteDesde).reversed()).toList()));
        Persona p = new Persona(); p.setNombre("Ana"); p.setApellidos("Pérez");
        Entrenador e = new Entrenador(); e.setId(1); e.setPersona(p);
        var entRepo = Fakes.proxy(EntrenadorRepository.class, new Repo().on("findById", a -> a[0].equals(1) ? Optional.of(e) : Optional.empty()));
        var terRepo = Fakes.proxy(TerceroRepository.class, new Repo().on("findById", a -> {
            int id = (Integer) a[0];
            if (id < 10 || id > 12) return Optional.empty();
            Tercero t = new Tercero(); t.setId(id); t.setNombre("Tercero " + id);
            t.setClase(id == 10 ? "EMPLEADO" : "CONTRATISTA"); t.setActivo(id != 12);
            return Optional.of(t);
        }));
        s = new VinculoPersonalService(repo, entRepo, terRepo, new AuditoriaService()) {
            @Override protected LocalDate hoy() { return HOY; }
        };
    }

    @Test
    void creaVinculoLaboralConTerceroEmpleado() {
        var v = s.crear(sol("LABORAL", "2026-01-01", null, "2500000", "MES", 10, null));
        assertEquals("VIGENTE", v.estado());
        assertEquals("Ana Pérez", v.entrenador());
        assertEquals("Tercero 10", v.tercero());
        assertEquals(b("2500000.00"), v.valor());
    }

    @Test
    void laModalidadExigeLaClaseDelTercero() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("LABORAL", "2026-01-01", null, "1", "MES", 11, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "1", "HORA", 10, null)));
        assertNotNull(s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "30000", "HORA", 11, null)));
    }

    @Test
    void terceroInactivoOInexistenteNoSirve() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "1", "HORA", 12, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "1", "HORA", 99, null)));
    }

    @Test
    void validaCamposObligatorios() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(new VinculoPersonalService.Solicitud(9, null, "LABORAL", d("2026-01-01"), null, b("1"), "MES", null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("OTRA", "2026-01-01", null, "1", "MES", null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("LABORAL", "2026-01-01", null, "1", "DIA", null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("LABORAL", "2026-01-01", null, "0", "MES", null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(sol("LABORAL", "2026-02-01", "2026-01-01", "1", "MES", null, null)));
        assertTrue(filas.isEmpty());
    }

    @Test
    void noPermiteDosVinculosVigentesALaVez() {
        s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", "2026-06-30", "30000", "HORA", null, null));
        assertThrows(IllegalStateException.class, () -> s.crear(sol("PRESTACION_SERVICIOS", "2026-06-30", null, "35000", "HORA", null, null)));
        assertThrows(IllegalStateException.class, () -> s.crear(sol("PRESTACION_SERVICIOS", "2025-12-01", "2026-01-01", "35000", "HORA", null, null)));
        // el dia siguiente si
        assertNotNull(s.crear(sol("PRESTACION_SERVICIOS", "2026-07-01", null, "35000", "HORA", null, null)));
        assertEquals(2, filas.size());
    }

    @Test
    void cambioDeTarifaCierraElAnteriorElDiaAntes() {
        s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "30000", "HORA", null, null));
        var nuevo = s.crear(sol("PRESTACION_SERVICIOS", "2026-09-01", null, "35000", "HORA", null, true));
        assertEquals(d("2026-08-31"), filas.get(0).getVigenteHasta());
        assertNull(nuevo.vigenteHasta());
        assertEquals(b("35000.00"), s.vigente(1, HOY).get().getValor());
        assertEquals(b("30000.00"), s.vigente(1, d("2026-08-31")).get().getValor());
        assertTrue(s.vigente(1, d("2025-12-31")).isEmpty());
    }

    @Test
    void sinCerrarVigenteElCambioDeTarifaSeRechaza() {
        s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "30000", "HORA", null, null));
        assertThrows(IllegalStateException.class, () -> s.crear(sol("PRESTACION_SERVICIOS", "2026-09-01", null, "35000", "HORA", null, null)));
    }

    @Test
    void unVinculoAnuladoNoEstorbaNiPaga() {
        var a = s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "30000", "HORA", null, null));
        s.anular(a.id());
        assertTrue(s.vigente(1, HOY).isEmpty());
        assertNotNull(s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "31000", "HORA", null, null)));
        assertThrows(IllegalStateException.class, () -> s.anular(a.id()));
        assertThrows(IllegalStateException.class, () -> s.cambiar(a.id(), new VinculoPersonalService.Cambio(null, false, d("2026-03-01"), false, null)));
    }

    @Test
    void terminarUnVinculoYNoCruzarConOtro() {
        var a = s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "30000", "HORA", null, null));
        s.crear(sol("PRESTACION_SERVICIOS", "2026-07-01", null, "35000", "HORA", null, true)); // a queda hasta 2026-06-30
        assertThrows(IllegalStateException.class, () -> s.cambiar(a.id(), new VinculoPersonalService.Cambio(null, false, null, true, null))); // sin fin se cruza
        assertThrows(IllegalArgumentException.class, () -> s.cambiar(a.id(), new VinculoPersonalService.Cambio(null, false, d("2025-12-31"), false, null)));
        var ok = s.cambiar(a.id(), new VinculoPersonalService.Cambio(null, false, d("2026-05-31"), false, "Termina antes"));
        assertEquals(d("2026-05-31"), ok.vigenteHasta());
        assertEquals("Termina antes", ok.descripcion());
        assertEquals("TERMINADO", ok.estado());
    }

    @Test
    void cambiarTerceroRevisaLaClase() {
        var a = s.crear(sol("PRESTACION_SERVICIOS", "2026-01-01", null, "30000", "HORA", null, null));
        assertThrows(IllegalArgumentException.class, () -> s.cambiar(a.id(), new VinculoPersonalService.Cambio(10, false, null, false, null)));
        assertEquals(11, s.cambiar(a.id(), new VinculoPersonalService.Cambio(11, false, null, false, null)).terceroId());
        assertNull(s.cambiar(a.id(), new VinculoPersonalService.Cambio(null, true, null, false, null)).terceroId());
    }

    @Test
    void estadosPorFecha() {
        assertEquals("FUTURO", s.crear(sol("LABORAL", "2027-01-01", null, "1", "MES", null, null)).estado());
        assertEquals("TERMINADO", s.crear(sol("LABORAL", "2025-01-01", "2025-12-31", "1", "MES", null, null)).estado());
        assertEquals(2, s.listar(1).size());
    }

    @Test
    void traslape() {
        assertTrue(VinculoPersonalService.seTraslapan(d("2026-01-01"), null, d("2030-01-01"), null));
        assertTrue(VinculoPersonalService.seTraslapan(d("2026-01-01"), d("2026-01-31"), d("2026-01-31"), null));
        assertFalse(VinculoPersonalService.seTraslapan(d("2026-01-01"), d("2026-01-30"), d("2026-01-31"), null));
    }
}
