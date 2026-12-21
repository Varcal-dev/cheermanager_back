package com.varcal.cheermanager.repository.Auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.query.Procedure;
import org.springframework.data.repository.query.Param;

import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Persona;

import java.time.LocalDateTime;
import java.util.Optional;

public interface UserRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByEmail(String email);
    Optional<Usuario> findByPersona(Persona persona);
    Optional<Usuario> findByTokenResetPassword(String token);

    boolean existsByUsername(String username);
    boolean existsByEmail(String email);

    long countByUsernameStartingWith(String base);

    /** Solo la marca, sin cargar el usuario entero: la consulta el filtro de autenticacion. Filtrada por club (JPQL). */
    @org.springframework.data.jpa.repository.Query("SELECT u.requiereCambioPassword FROM Usuario u WHERE u.id = :id")
    Optional<Boolean> buscarRequiereCambioPassword(@Param("id") Integer id);

    /**
     * Anota UN intento de clave fallido de forma ATOMICA (una sola sentencia): con peticiones en paralelo cada intento
     * cuenta, y el que llega al maximo bloquea la cuenta hasta {@code hasta}. Orden de los SET importa en MySQL: se
     * evaluan de izquierda a derecha, asi que el bloqueo se decide con el contador ANTES de sumarle este intento.
     * Solo cuenta si la cuenta no esta ya bloqueada. Filtrada por club (JPQL).
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("UPDATE Usuario u SET "
            + "u.bloqueado = CASE WHEN u.intentosFallidos + 1 >= :max THEN true ELSE u.bloqueado END, "
            + "u.bloqueadoHasta = CASE WHEN u.intentosFallidos + 1 >= :max THEN :hasta ELSE u.bloqueadoHasta END, "
            + "u.intentosFallidos = u.intentosFallidos + 1 "
            + "WHERE u.id = :id AND u.bloqueado = false")
    int registrarIntentoFallido(@Param("id") Integer id, @Param("max") int max,
            @Param("hasta") java.time.LocalDateTime hasta);

    /** Desde cuando valen las sesiones del usuario (ver Usuario.cerrarSesiones). Filtrada por club (JPQL). */
    @org.springframework.data.jpa.repository.Query("SELECT u.sesionesDesdeMs FROM Usuario u WHERE u.id = :id")
    Optional<Long> buscarSesionesDesdeMs(@Param("id") Integer id);

    /** Usuarios DESACTIVADOS de un club. Nativo por el mismo motivo (el @SQLRestriction los oculta): se filtra el club a mano. */
    @org.springframework.data.jpa.repository.Query(
            value = "SELECT * FROM usuarios WHERE club_id = :clubId AND activo = false", nativeQuery = true)
    java.util.List<Usuario> findInactivosDelClub(@Param("clubId") Integer clubId);

    /** Reactiva un usuario desactivado por su id (nativo, ver arriba). Devuelve cuantas filas cambio. */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query(
            value = "UPDATE usuarios SET activo = true WHERE id = :id AND club_id = :clubId AND activo = false",
            nativeQuery = true)
    int reactivarPorId(@Param("id") Long id, @Param("clubId") Integer clubId);

    /**
     * Usuarios de una persona en un club, ACTIVOS O NO. Nativo porque @SQLRestriction oculta los desactivados; el
     * club se filtra a mano.
     */
    @org.springframework.data.jpa.repository.Query(
            value = "SELECT COUNT(*) FROM usuarios WHERE persona_id = :personaId AND club_id = :clubId",
            nativeQuery = true)
    long contarPorPersona(@Param("personaId") Integer personaId, @Param("clubId") Integer clubId);

    /**
     * Reactiva el usuario desactivado de una persona. Es SQL nativo a proposito: Usuario lleva
     * @SQLRestriction("activo = true"), asi que JPA no "ve" los usuarios desactivados. Al ser nativo
     * tampoco aplica el filtro de tenant de Hibernate, por eso el club se pasa y se filtra a mano.
     * Devuelve cuantas filas reactivo (0 si la persona no tiene usuario o ya estaba activo).
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query(
            value = "UPDATE usuarios SET activo = true WHERE persona_id = :personaId AND club_id = :clubId AND activo = false",
            nativeQuery = true)
    int reactivarPorPersona(@Param("personaId") Integer personaId, @Param("clubId") Integer clubId);

}