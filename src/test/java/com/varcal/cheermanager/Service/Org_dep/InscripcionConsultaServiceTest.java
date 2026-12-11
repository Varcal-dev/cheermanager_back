package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Collections;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Org_dep.DeportistaInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.DeportistaNoInscritoDTO;
import com.varcal.cheermanager.DTO.Org_dep.InscripcionDetalleDto;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Consultas de inscripciones: conversion de las filas de las vistas SQL a DTO (tipos que cambian segun el driver). */
class InscripcionConsultaServiceTest {

    InscripcionRepository inscripciones;
    FacturaRepository facturas;
    InscripcionConsultaService servicio;

    @BeforeEach
    void setUp() {
        inscripciones = mock(InscripcionRepository.class);
        facturas = mock(FacturaRepository.class);
        servicio = new InscripcionConsultaService();
        Fakes.inyectar(servicio, "inscripcionRepository", inscripciones);
        Fakes.inyectar(servicio, "facturaRepository", facturas);
    }

    @Test
    void elDetalleConvierteNumerosFechasSqlYBooleanosNumericos() {
        Object[] fila = { 5, 7L, "Ana Perez", "Nivel 2", java.sql.Date.valueOf("2026-01-15"), "2026-12-31",
                "ACTIVA", "Mensual", null, 1 };
        when(inscripciones.obtenerVistaInscripcionesDetalle()).thenReturn(Collections.singletonList(fila));

        InscripcionDetalleDto d = servicio.obtenerDetalleInscripcionesDTO().get(0);

        assertEquals(5L, d.getInscripcionId());
        assertEquals(7L, d.getDeportistaId());
        assertEquals(LocalDate.of(2026, 1, 15), d.getFechaInscripcion());
        assertEquals(LocalDate.of(2026, 12, 31), d.getFechaVencimiento());
        assertNull(d.getGrupoAsignado());
        assertTrue(d.getDocumentosCompletos());
    }

    @Test
    void losDocumentosCompletosAdmitenCeroNuloYTexto() {
        Object[] cero = { 1, 1, "a", "n", null, null, "e", "p", "g", 0 };
        Object[] nulo = { 2, 2, "a", "n", null, null, "e", "p", "g", null };
        Object[] texto = { 3, 3, "a", "n", null, null, "e", "p", "g", "true" };
        when(inscripciones.obtenerVistaInscripcionesDetalle()).thenReturn(List.of(cero, nulo, texto));

        List<InscripcionDetalleDto> r = servicio.obtenerDetalleInscripcionesDTO();

        assertFalse(r.get(0).getDocumentosCompletos());
        assertNull(r.get(1).getDocumentosCompletos());
        assertTrue(r.get(2).getDocumentosCompletos());
        assertNull(r.get(0).getFechaInscripcion());
    }

    @Test
    void losNoInscritosTraenIdNombreYNivel() {
        when(inscripciones.obtenerVistaDeportistasNoInscritos())
                .thenReturn(Collections.singletonList(new Object[] { 9L, "Luis Gomez", "Nivel 1" }));

        DeportistaNoInscritoDTO d = servicio.obtenerDeportistasNoInscritosDTO().get(0);

        assertEquals(9, d.getDeportistaId());
        assertEquals("Luis Gomez", d.getNombreCompleto());
        assertEquals("Nivel 1", d.getNivel());
    }

    @Test
    void losInscritosConviertenElValorMensualDeCualquierTipoNumerico() {
        Object[] fila = { 4, "Ana", "Perez", "300", java.sql.Date.valueOf("2012-05-01"), "F", "Nivel 2",
                java.sql.Date.valueOf("2026-01-15"), java.sql.Date.valueOf("2026-12-31"), "ACTIVA", "Plan", "Mensual",
                120000.5d, "Activo", "Grupo A" };
        when(inscripciones.obtenerVistaDeportistasInscritos()).thenReturn(Collections.singletonList(fila));

        DeportistaInscritoDTO d = servicio.obtenerDeportistasInscritosDTO().get(0);

        assertEquals(4, d.getDeportistaId());
        assertEquals(new BigDecimal("120000.5"), d.getValorMensual());
        assertEquals(LocalDate.of(2012, 5, 1), d.getFechaNacimiento());
        assertEquals("Grupo A", d.getGrupoEntrenamiento());
    }

    @Test
    void lasFacturasDeUnaInscripcionInexistenteFallan() {
        when(inscripciones.existsById(99)).thenReturn(false);
        assertThrows(RuntimeException.class, () -> servicio.obtenerFacturasDeInscripcion(99));
        verify(facturas, never()).findByInscripcionId(any());
    }

    @Test
    void lasFacturasDeUnaInscripcionExistenteSeDevuelven() {
        Factura f = new Factura();
        when(inscripciones.existsById(3)).thenReturn(true);
        when(facturas.findByInscripcionId(3)).thenReturn(List.of(f));
        assertEquals(List.of(f), servicio.obtenerFacturasDeInscripcion(3));
    }
}
