package com.varcal.cheermanager.repository.Horario_Asistencia;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Horario_Asistencia.Asistencia;

public interface AsistenciaRepository extends JpaRepository<Asistencia, Integer> {

    Optional<Asistencia> findByDeportistaIdAndHorarioIdAndFecha(Integer deportistaId, Integer horarioId, LocalDate fecha);

    List<Asistencia> findByHorarioIdAndFecha(Integer horarioId, LocalDate fecha);

    List<Asistencia> findByDeportistaIdOrderByFechaDesc(Integer deportistaId);

    List<Asistencia> findByDeportistaIdAndFechaBetweenOrderByFechaDesc(Integer deportistaId, LocalDate desde, LocalDate hasta);

    @Query("SELECT a FROM Asistencia a "
            + "JOIN HorarioEntrenamiento he ON he.horario = a.horario "
            + "WHERE he.grupoEntrenamiento.id = :grupoId AND a.fecha = :fecha")
    List<Asistencia> findByGrupoIdAndFecha(@Param("grupoId") Integer grupoId, @Param("fecha") LocalDate fecha);

    // Asistencias de un grupo en un periodo (fecha inicio y fin, ambas incluidas): lo más reciente primero.
    @Query("SELECT a FROM Asistencia a "
            + "JOIN HorarioEntrenamiento he ON he.horario = a.horario "
            + "WHERE he.grupoEntrenamiento.id = :grupoId AND a.fecha BETWEEN :desde AND :hasta "
            + "ORDER BY a.fecha DESC, a.id ASC")
    List<Asistencia> findByGrupoIdAndFechaBetween(@Param("grupoId") Integer grupoId,
            @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    @Query("SELECT COUNT(a) FROM Asistencia a WHERE a.deportista.id = :deportistaId "
            + "AND a.fecha BETWEEN :desde AND :hasta AND a.estadoAsistencia.estado = :estado")
    long contarPorDeportistaYEstadoEnRango(@Param("deportistaId") Integer deportistaId,
            @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta, @Param("estado") String estado);

    long countByDeportistaIdAndFechaBetween(Integer deportistaId, LocalDate desde, LocalDate hasta);

    // --- Agregados nuevos para el dashboard de Horarios ---

    // Total de registros de asistencia de un grupo en un rango (base del %).
    @Query("SELECT COUNT(a) FROM Asistencia a JOIN HorarioEntrenamiento he ON he.horario = a.horario "
            + "WHERE he.grupoEntrenamiento.id = :grupoId AND a.fecha BETWEEN :desde AND :hasta")
    long contarTotalPorGrupoEnRango(@Param("grupoId") Integer grupoId,
            @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    // Registros con un estado específico (ej. "Presente") de un grupo en un rango.
    @Query("SELECT COUNT(a) FROM Asistencia a JOIN HorarioEntrenamiento he ON he.horario = a.horario "
            + "WHERE he.grupoEntrenamiento.id = :grupoId AND a.fecha BETWEEN :desde AND :hasta "
            + "AND a.estadoAsistencia.estado = :estado")
    long contarPorGrupoYEstadoEnRango(@Param("grupoId") Integer grupoId,
            @Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta, @Param("estado") String estado);

    // Igual que las dos anteriores pero sin filtrar por grupo — asistencia
    // general del club completo, para el resumen del dashboard.
    @Query("SELECT COUNT(a) FROM Asistencia a WHERE a.fecha BETWEEN :desde AND :hasta")
    long contarTotalEnRango(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    @Query("SELECT COUNT(a) FROM Asistencia a WHERE a.fecha BETWEEN :desde AND :hasta AND a.estadoAsistencia.estado = :estado")
    long contarPorEstadoEnRango(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta, @Param("estado") String estado);

    /** Registros del rango con estado, deportista, persona y horario ya cargados (para las metricas, sin N+1). */
    @Query("SELECT a FROM Asistencia a JOIN FETCH a.estadoAsistencia JOIN FETCH a.deportista d JOIN FETCH d.persona "
            + "JOIN FETCH a.horario WHERE a.fecha BETWEEN :desde AND :hasta")
    List<Asistencia> enRangoConDetalle(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** [grupoId, estado, cantidad] de todo el club en el rango, en una sola consulta (dashboard de Horarios). */
    @Query("SELECT he.grupoEntrenamiento.id, a.estadoAsistencia.estado, COUNT(a) FROM Asistencia a "
            + "JOIN HorarioEntrenamiento he ON he.horario = a.horario WHERE a.fecha BETWEEN :desde AND :hasta "
            + "GROUP BY he.grupoEntrenamiento.id, a.estadoAsistencia.estado")
    List<Object[]> conteoPorGrupoYEstado(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);

    /** [deportistaId, estado, cantidad] de todo el club en el rango, en una sola consulta. */
    @Query("SELECT a.deportista.id, a.estadoAsistencia.estado, COUNT(a) FROM Asistencia a "
            + "WHERE a.fecha BETWEEN :desde AND :hasta GROUP BY a.deportista.id, a.estadoAsistencia.estado")
    List<Object[]> conteoPorDeportistaYEstado(@Param("desde") LocalDate desde, @Param("hasta") LocalDate hasta);
}
