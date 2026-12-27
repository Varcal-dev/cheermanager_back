package com.varcal.cheermanager.Service.Evaluaciones.Rutina;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DeduccionRutinaDTO;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.NivelCompetencia;

class CierreRutinaTest {

    private static NivelCompetencia nivel(String max, String excelente, String superior) {
        NivelCompetencia n = new NivelCompetencia();
        n.setNombre("N");
        n.setPuntajeMaximo(max == null ? null : new BigDecimal(max));
        n.setUmbralExcelente(excelente == null ? null : new BigDecimal(excelente));
        n.setUmbralSuperior(superior == null ? null : new BigDecimal(superior));
        return n;
    }

    private static DeduccionRutinaDTO ded(String tipo, int cantidad, String puntos) {
        DeduccionRutinaDTO d = new DeduccionRutinaDTO();
        d.setTipo(tipo);
        d.setCantidad(cantidad);
        d.setPuntosUnitarios(new BigDecimal(puntos));
        return d;
    }

    @Test
    void sinDeduccionesElFinalEsElPorcentaje() {
        var c = CierreRutina.calcular(new BigDecimal("40.00"), nivel("50", null, null), null);
        assertEquals(0, new BigDecimal("80.00").compareTo(c.porcentaje()));
        assertEquals(0, new BigDecimal("80.00").compareTo(c.puntajeFinal()));
        assertEquals(0, BigDecimal.ZERO.compareTo(c.deduccionesTotal()));
        assertNull(c.banda());
    }

    @Test
    void deduccionesSeRestanSobreCien() {
        var c = CierreRutina.calcular(new BigDecimal("42.50"), nivel("42.5", null, null),
                List.of(ded("caida", 2, "1.5"), ded("TIEMPO", 1, "0.5")));
        assertEquals(0, new BigDecimal("100.00").compareTo(c.porcentaje()));
        assertEquals(0, new BigDecimal("3.50").compareTo(c.deduccionesTotal()));
        assertEquals(0, new BigDecimal("96.50").compareTo(c.puntajeFinal()));
        assertEquals(2, c.deducciones().size());
        assertEquals("CAIDA", c.deducciones().get(0).getTipo());
    }

    @Test
    void elFinalNuncaEsNegativo() {
        var c = CierreRutina.calcular(new BigDecimal("5"), nivel("50", null, null), List.of(ded("OTRA", 10, "20")));
        assertEquals(0, BigDecimal.ZERO.compareTo(c.puntajeFinal()));
    }

    @Test
    void novicePorBandaUsaElBrutoYNoAdmiteDeducciones() {
        NivelCompetencia n = nivel("18", "70", "85");
        assertEquals("Superior", CierreRutina.calcular(new BigDecimal("16"), n, null).banda());
        assertEquals("Excelente", CierreRutina.calcular(new BigDecimal("13"), n, null).banda());
        var bajo = CierreRutina.calcular(new BigDecimal("6"), n, null);
        assertEquals("Competente", bajo.banda());
        assertEquals(0, new BigDecimal("6.00").compareTo(bajo.puntajeFinal()));
        assertThrows(IllegalArgumentException.class,
                () -> CierreRutina.calcular(new BigDecimal("6"), n, List.of(ded("CAIDA", 1, "1"))));
    }

    @Test
    void nivelSinMaximoNoCierraNiAdmiteDeducciones() {
        var c = CierreRutina.calcular(new BigDecimal("10"), nivel(null, null, null), null);
        assertNull(c.puntajeFinal());
        assertNull(c.porcentaje());
        assertThrows(IllegalArgumentException.class,
                () -> CierreRutina.calcular(new BigDecimal("10"), nivel(null, null, null), List.of(ded("CAIDA", 1, "1"))));
    }

    @Test
    void tipoInvalidoSeRechaza() {
        assertThrows(IllegalArgumentException.class,
                () -> CierreRutina.calcular(new BigDecimal("10"), nivel("50", null, null), List.of(ded("RARA", 1, "1"))));
    }
}
