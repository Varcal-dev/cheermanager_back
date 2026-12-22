package com.varcal.cheermanager;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.TimeZone;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** F2/F3 (back): "hoy" y "mes actual" salen de la zona del club, no de la de la maquina. */
class ZonaHorariaTest {

    private TimeZone original;

    @BeforeEach
    void guardar() {
        original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")); // una maquina en UTC
    }

    @AfterEach
    void restaurar() {
        TimeZone.setDefault(original);
    }

    @Test
    void sinConfiguracionQuedaEnBogota() {
        CheermanagerApplication.fijarZonaHoraria(null);
        assertEquals("America/Bogota", TimeZone.getDefault().getID());
        CheermanagerApplication.fijarZonaHoraria("  ");
        assertEquals("America/Bogota", TimeZone.getDefault().getID());
    }

    @Test
    void unaZonaInexistenteNoDejaLaJvmEnUtc() {
        CheermanagerApplication.fijarZonaHoraria("Mars/Olympus");
        assertEquals("America/Bogota", TimeZone.getDefault().getID());
    }

    @Test
    void sePuedeCambiarPorVariable() {
        CheermanagerApplication.fijarZonaHoraria("America/Mexico_City");
        assertEquals("America/Mexico_City", TimeZone.getDefault().getID());
    }

    @Test
    void deNocheEnColombiaElDiaYElMesSiguenSiendoLosDeColombia() {
        // 1 ene 2027 03:00 UTC = 31 dic 2026 22:00 en Bogota
        var instante = ZonedDateTime.of(2027, 1, 1, 3, 0, 0, 0, ZoneId.of("UTC")).toInstant();
        CheermanagerApplication.fijarZonaHoraria(null);
        LocalDate hoy = LocalDate.ofInstant(instante, ZoneId.systemDefault());
        assertEquals(LocalDate.of(2026, 12, 31), hoy);
        assertEquals(java.time.YearMonth.of(2026, 12), java.time.YearMonth.from(hoy));
    }
}
