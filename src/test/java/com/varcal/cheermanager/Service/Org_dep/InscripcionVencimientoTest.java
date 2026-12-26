package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.Models.Org_dep.Inscripcion.EstadoInscripcion;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;

class InscripcionVencimientoTest {

    private static Inscripcion insc(EstadoInscripcion e, LocalDate venc) {
        Inscripcion i = new Inscripcion();
        i.setEstado(e);
        i.setFechaVencimiento(venc);
        return i;
    }

    @Test
    void vigenteEnRespetaEstadoYVencimiento() {
        LocalDate hoy = LocalDate.of(2026, 12, 25);
        assertTrue(insc(EstadoInscripcion.Activa, null).vigenteEn(hoy));
        assertTrue(insc(EstadoInscripcion.Activa, hoy).vigenteEn(hoy));
        assertFalse(insc(EstadoInscripcion.Activa, hoy.minusDays(1)).vigenteEn(hoy));
        assertFalse(insc(EstadoInscripcion.Inactiva, null).vigenteEn(hoy));
    }

    @Test
    @SuppressWarnings("unchecked")
    void vencerPasaLasVencidasAInactiva() {
        LocalDate hoy = LocalDate.of(2026, 12, 25);
        Inscripcion vieja = insc(EstadoInscripcion.Activa, hoy.minusDays(3));
        InscripcionRepository repo = mock(InscripcionRepository.class);
        when(repo.findByEstadoAndFechaVencimientoBefore(EstadoInscripcion.Activa, hoy)).thenReturn(List.of(vieja));

        int n = new InscripcionVencimientoService(repo).vencerHasta(hoy);

        assertEquals(1, n);
        assertEquals(EstadoInscripcion.Inactiva, vieja.getEstado());
        verify(repo).saveAll(any());
    }
}
