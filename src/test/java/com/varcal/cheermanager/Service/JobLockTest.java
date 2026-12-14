package com.varcal.cheermanager.Service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class JobLockTest {

    @Test
    void soloQuienInsertaLaFilaEjecuta() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(contains("INSERT IGNORE"), any(Object[].class))).thenReturn(1, 0);
        JobLock lock = new JobLock(jdbc);
        assertTrue(lock.adquirir("X", "2026-12-12"));
        assertFalse(lock.adquirir("X", "2026-12-12"));
    }

    @Test
    void siLaBaseFallaOmiteLaEjecucion() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new RuntimeException("caida"));
        assertFalse(new JobLock(jdbc).adquirir("X", "k"));
    }
}
