package com.varcal.cheermanager.Service.Financiero;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Financiero.Descuento;
import com.varcal.cheermanager.repository.Financiero.ConvenioRepository;
import com.varcal.cheermanager.repository.Financiero.DescuentoRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Descuentos: uno en uso por un convenio no se borra (se desactiva) y actualizar copia todos los campos editables. */
class DescuentoServiceTest {

    DescuentoRepository repo = mock(DescuentoRepository.class);
    ConvenioRepository convenios = mock(ConvenioRepository.class);
    DescuentoService servicio;

    @BeforeEach
    void preparar() {
        servicio = new DescuentoService();
        Fakes.inyectar(servicio, "repository", repo);
        Fakes.inyectar(servicio, "convenioRepository", convenios);
        when(repo.save(any(Descuento.class))).thenAnswer(a -> a.getArgument(0));
    }

    private static Descuento descuento(String nombre, String porcentaje) {
        Descuento d = new Descuento();
        d.setNombre(nombre);
        d.setDescripcion("desc " + nombre);
        d.setPorcentaje(new BigDecimal(porcentaje));
        d.setFechaInicio(LocalDate.of(2026, 1, 1));
        d.setFechaFin(LocalDate.of(2026, 12, 31));
        d.setActivo(true);
        return d;
    }

    @Test
    void eliminarUnDescuentoInexistenteDevuelveFalso() {
        when(repo.existsById(9)).thenReturn(false);
        assertFalse(servicio.eliminar(9));
        verify(repo, never()).deleteById(any());
    }

    @Test
    void unDescuentoEnUsoPorUnConvenioNoSeElimina() {
        when(repo.existsById(3)).thenReturn(true);
        when(convenios.existsByDescuentoId(3)).thenReturn(true);
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.eliminar(3));
        assertTrue(e.getMessage().contains("Desact"), e.getMessage());
        verify(repo, never()).deleteById(any());
    }

    @Test
    void unDescuentoSinUsoSeElimina() {
        when(repo.existsById(3)).thenReturn(true);
        when(convenios.existsByDescuentoId(3)).thenReturn(false);
        assertTrue(servicio.eliminar(3));
        verify(repo).deleteById(3);
    }

    @Test
    void actualizarCopiaTodosLosCamposEditablesYPermiteDesactivar() {
        Descuento actual = descuento("Hermanos", "10");
        when(repo.findById(1)).thenReturn(Optional.of(actual));
        Descuento nuevo = descuento("Hermanos 2026", "15.50");
        nuevo.setActivo(false);
        Descuento r = servicio.actualizar(1, nuevo).orElseThrow();
        assertEquals("Hermanos 2026", r.getNombre());
        assertEquals(new BigDecimal("15.50"), r.getPorcentaje());
        assertFalse(r.getActivo());
    }

    @Test
    void actualizarUnDescuentoInexistenteDevuelveVacio() {
        when(repo.findById(404)).thenReturn(Optional.empty());
        assertTrue(servicio.actualizar(404, descuento("X", "5")).isEmpty());
        verify(repo, never()).save(any(Descuento.class));
    }
}
