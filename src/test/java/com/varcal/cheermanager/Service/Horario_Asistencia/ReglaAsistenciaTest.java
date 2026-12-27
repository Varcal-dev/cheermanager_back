package com.varcal.cheermanager.Service.Horario_Asistencia;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ReglaAsistenciaTest {

    @Test
    void asistenPresenteYTarde() {
        assertTrue(ReglaAsistencia.asistio("Presente"));
        assertTrue(ReglaAsistencia.asistio("Tarde"));
        assertFalse(ReglaAsistencia.asistio("Ausente"));
        assertFalse(ReglaAsistencia.asistio("Justificado"));
    }

    @Test
    void justificadoNoEntraAlDenominador() {
        assertFalse(ReglaAsistencia.cuenta("Justificado"));
        assertTrue(ReglaAsistencia.cuenta("Ausente"));
    }

    @Test
    void riesgoExigeMinimoDeSesionesYUmbral() {
        assertFalse(ReglaAsistencia.enRiesgo(0, 2));   // pocas sesiones
        assertTrue(ReglaAsistencia.enRiesgo(2, 4));    // 50 %
        assertFalse(ReglaAsistencia.enRiesgo(7, 10));  // 70 % justo no es riesgo
        assertTrue(ReglaAsistencia.enRiesgo(6, 10));
    }
}
