package com.varcal.cheermanager.Service.Costos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Service.Costos.CentroCostoService.CentroRequest;
import com.varcal.cheermanager.Service.Costos.CentroCostoService.LineaRequest;
import com.varcal.cheermanager.testsupport.CentrosFalsos;

/** F2 2.1: catalogo de centros y reglas del reparto. */
class CentroCostoServiceTest {
    CentrosFalsos f;
    CentroCostoService s;

    @BeforeEach
    void preparar() {
        f = new CentrosFalsos();
        s = f.servicio;
    }

    @Test
    void elClubNuevoRecibeAdministracionAlListar() {
        var l = s.listar();
        assertEquals(1, l.size());
        assertEquals("Administración", l.get(0).nombre());
        assertEquals("ADMINISTRACION", l.get(0).tipo());
        assertEquals(1, s.listar().size(), "no se duplica");
    }

    @Test
    void validaNombreTipoYVinculos() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("A", "OTRO", null, null, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("Bodega", "RARO", null, null, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("Bodega", "OTRO", 1, null, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("Élite", "GRUPO", 99, null, true)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("Nacional", "EVENTO", null, 99, true)));
        var g = s.crear(new CentroRequest("Élite", "GRUPO", 1, null, true));
        assertEquals("Grupo 1", g.grupoNombre());
        var e = s.crear(new CentroRequest("Nacional 2026", "EVENTO", null, 1, true));
        assertEquals("Nacional", e.eventoNombre());
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("élite", "OTRO", null, null, true)), "nombre repetido sin importar mayusculas");
    }

    @Test
    void soloHayUnCentroDeAdministracion() {
        s.listar();
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CentroRequest("Otra administración", "ADMINISTRACION", null, null, true)));
    }

    @Test
    void elRepartoDeUnaPlantillaEsSoloPorPorcentaje() {
        Integer a = f.centro("Grupo A");
        assertThrows(IllegalArgumentException.class, () -> s.reemplazar("RECURRENTE", 1, null, List.of(new LineaRequest(a, null, new BigDecimal("1000")))));
        var r = s.reemplazar("RECURRENTE", 1, null, List.of(new LineaRequest(a, new BigDecimal("100"), null)));
        assertEquals(1, r.lineas().size());
        assertNull(r.lineas().get(0).valor());
    }

    @Test
    void losCentavosSobrantesVanALaLineaMayor() {
        Integer a = f.centro("Centro A"), b = f.centro("Centro B"), c = f.centro("Centro C");
        var r = s.reemplazar("OBLIGACION", 7, new BigDecimal("100.00"), List.of(
                new LineaRequest(a, new BigDecimal("33.3333"), null), new LineaRequest(b, new BigDecimal("33.3333"), null), new LineaRequest(c, new BigDecimal("33.3334"), null)));
        assertEquals(0, new BigDecimal("100.00").compareTo(r.lineas().stream().map(x -> x.valor()).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertEquals(0, r.sinAsignar().signum());
    }

    @Test
    void reemplazarSustituyeElRepartoAnterior() {
        Integer a = f.centro("Centro A"), b = f.centro("Centro B");
        s.reemplazar("OBLIGACION", 7, new BigDecimal("1000"), List.of(new LineaRequest(a, new BigDecimal("100"), null)));
        var r = s.reemplazar("OBLIGACION", 7, new BigDecimal("1000"), List.of(new LineaRequest(b, new BigDecimal("100"), null)));
        assertEquals(1, r.lineas().size());
        assertEquals("Centro B", r.lineas().get(0).centroNombre());
    }

    @Test
    void noAdmiteMasDeVeinteLineas() {
        var l = new java.util.ArrayList<LineaRequest>();
        for (int i = 0; i < 21; i++) l.add(new LineaRequest(f.centro("C" + i), new BigDecimal("1"), null));
        assertThrows(IllegalArgumentException.class, () -> s.reemplazar("OBLIGACION", 1, new BigDecimal("1000"), l));
    }
}
