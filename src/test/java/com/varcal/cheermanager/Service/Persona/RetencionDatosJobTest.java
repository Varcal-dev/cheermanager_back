package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.varcal.cheermanager.Service.JobLock;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

/** B2: auditoria y log_acceso se purgan por club, en lotes, con el plazo configurado. */
class RetencionDatosJobTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TenantLookupRepository lookup = mock(TenantLookupRepository.class);
    private final JobLock lock = mock(JobLock.class);
    private final LocalDateTime ahora = LocalDateTime.of(2026, 12, 20, 3, 0);

    @Test
    void borraEnLotesHastaTerminarYUsaElPlazoDeCadaTabla() {
        when(lookup.idsClubesActivos()).thenReturn(List.of(2));
        // auditoria: un lote lleno y otro parcial; log_acceso: nada
        when(jdbc.update(contains("FROM auditoria"), eq(2), any(LocalDateTime.class))).thenReturn(5000, 12);
        when(jdbc.update(contains("FROM log_acceso"), eq(2), any(LocalDateTime.class))).thenReturn(0);

        int[] r = new RetencionDatosJob(jdbc, lookup, lock, 24, 12).purgar(ahora);

        assertArrayEquals(new int[] { 5012, 0 }, r);
        verify(jdbc).update(contains("FROM auditoria"), eq(2), eq(ahora.minusMonths(24)));
        verify(jdbc, times(2)).update(contains("FROM auditoria"), eq(2), any(LocalDateTime.class));
        verify(jdbc).update(contains("FROM log_acceso"), eq(2), eq(ahora.minusMonths(12)));
    }

    @Test
    void ceroMesesDesactivaLaPurgaDeEsaTabla() {
        when(lookup.idsClubesActivos()).thenReturn(List.of(2));
        new RetencionDatosJob(jdbc, lookup, lock, 0, 0).purgar(ahora);
        verify(jdbc, never()).update(any(String.class), anyInt(), any(LocalDateTime.class));
    }

    @Test
    void sinCandadoNoSePurga() {
        when(lock.adquirir(eq("retencion-datos"), any())).thenReturn(false);
        new RetencionDatosJob(jdbc, lookup, lock, 24, 12).ejecutar();
        verify(lookup, never()).idsClubesActivos();
    }

    @Test
    void unClubQueFallaNoDetieneAlosDemas() {
        when(lookup.idsClubesActivos()).thenReturn(List.of(2, 3));
        when(jdbc.update(contains("FROM auditoria"), eq(2), any(LocalDateTime.class))).thenThrow(new RuntimeException("x"));
        new RetencionDatosJob(jdbc, lookup, lock, 24, 12).purgar(ahora);
        verify(jdbc).update(contains("FROM auditoria"), eq(3), any(LocalDateTime.class));
    }
}
