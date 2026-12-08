package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Service.Org_dep.PlanGruposReglas.Franja;
import com.varcal.cheermanager.Service.Org_dep.PlanGruposReglas.GrupoConFranjas;

/** Varios grupos por deportista: el plan limita las sesiones por semana y los horarios no se pueden cruzar. */
class PlanGruposReglasTest {

    private static Franja f(int dia, String nombre, int hIni, int hFin) {
        return new Franja(dia, nombre, LocalTime.of(hIni, 0), LocalTime.of(hFin, 0));
    }

    private static GrupoConFranjas g(int id, String nombre, Franja... franjas) {
        return new GrupoConFranjas(id, nombre, List.of(franjas));
    }

    @Test
    void franjasDelMismoDiaQueSePisanSeCruzan() {
        assertTrue(PlanGruposReglas.solapan(f(1, "Lunes", 17, 19), f(1, "Lunes", 18, 20)));
    }

    @Test
    void queUnaTermineCuandoEmpiezaLaOtraNoEsCruce() {
        assertFalse(PlanGruposReglas.solapan(f(1, "Lunes", 17, 19), f(1, "Lunes", 19, 21)));
    }

    @Test
    void dosDiasDistintosNuncaSeCruzan() {
        assertFalse(PlanGruposReglas.solapan(f(1, "Lunes", 17, 19), f(2, "Martes", 17, 19)));
    }

    @Test
    void unaFranjaSinHorasNoSeConsideraCruce() {
        assertFalse(PlanGruposReglas.solapan(new Franja(1, "Lunes", null, null), f(1, "Lunes", 17, 19)));
    }

    @Test
    void lasSesionesSemanalesSonLosDiasDistintosNoLosBloques() {
        assertEquals(2, g(1, "A", f(1, "Lunes", 8, 9), f(1, "Lunes", 17, 18), f(3, "Miércoles", 17, 18)).sesionesSemanales());
    }

    @Test
    void sinGruposActualesYConPlanSuficientePuedeEntrar() {
        assertNull(PlanGruposReglas.motivoNoPuedeEntrar(2, List.of(), g(1, "A", f(1, "Lunes", 17, 19), f(3, "Miércoles", 17, 19))));
    }

    @Test
    void siYaPerteneceAlGrupoSeRechaza() {
        String m = PlanGruposReglas.motivoNoPuedeEntrar(5, List.of(g(1, "A", f(1, "Lunes", 17, 19))), g(1, "A", f(1, "Lunes", 17, 19)));
        assertEquals("Ya pertenece a este grupo", m);
    }

    @Test
    void unGrupoSinHorariosSiempreSePuedeAgregar() {
        assertNull(PlanGruposReglas.motivoNoPuedeEntrar(1, List.of(g(1, "A", f(1, "Lunes", 17, 19))), g(2, "Sin horario")));
    }

    @Test
    void elCruceDeHorarioSeRechazaConElNombreDelGrupoEnConflicto() {
        String m = PlanGruposReglas.motivoNoPuedeEntrar(5, List.of(g(1, "Peewee", f(1, "Lunes", 17, 19))),
                g(2, "Junior", f(1, "Lunes", 18, 20)));
        assertNotNull(m);
        assertTrue(m.contains("Peewee") && m.contains("Lunes") && m.contains("17:00"), m);
    }

    @Test
    void elPlanLimitaLasSesionesSemanalesSumadas() {
        // plan de 2 sesiones: ya usa 2 (lunes y miercoles); un tercer dia lo supera
        String m = PlanGruposReglas.motivoNoPuedeEntrar(2,
                List.of(g(1, "A", f(1, "Lunes", 17, 19), f(3, "Miércoles", 17, 19))),
                g(2, "B", f(5, "Viernes", 17, 19)));
        assertNotNull(m);
        assertTrue(m.contains("permite 2 sesiones") && m.contains("ya usa 2") && m.contains("suma 1"), m);
    }

    @Test
    void conUnaSolaSesionDePlanElTextoVaEnSingular() {
        String m = PlanGruposReglas.motivoNoPuedeEntrar(1, List.of(g(1, "A", f(1, "Lunes", 17, 19))), g(2, "B", f(2, "Martes", 17, 19)));
        assertTrue(m.contains("permite 1 sesión por semana"), m);
    }

    @Test
    void sinDatoDePlanNoSeLimitanLasSesiones() {
        assertNull(PlanGruposReglas.motivoNoPuedeEntrar(null,
                List.of(g(1, "A", f(1, "Lunes", 17, 19), f(2, "Martes", 17, 19))),
                g(2, "B", f(3, "Miércoles", 17, 19), f(4, "Jueves", 17, 19))));
    }
}
