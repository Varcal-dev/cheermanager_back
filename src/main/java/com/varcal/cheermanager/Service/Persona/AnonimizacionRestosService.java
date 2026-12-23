package com.varcal.cheermanager.Service.Persona;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * B1: lo que la anonimizacion no alcanza con las entidades de la persona. Borra o neutraliza los datos personales de
 * un titular en las tablas satelite: contactos de emergencia, lesiones, documentos, ficha deportiva, notificaciones,
 * solicitudes del titular, interesados y preregistros (por correo), envios de comunicados, accesos y auditoria.
 *
 * Todo es SQL con club_id (el filtro de club de Hibernate no actua sobre SQL nativo) y se ejecuta dentro de la
 * transaccion de AnonimizacionService. Las facturas, pagos, asistencias y evaluaciones NO se tocan.
 *
 * Limite conocido: interesados, preregistros y comunicados no estan ligados a la persona; se encuentran por el
 * correo (o telefono) que tenia el titular o su acudiente. Si dieron otro correo en el formulario, ese registro queda.
 */
@Service
public class AnonimizacionRestosService {

    static final String NEUTRO = "Titular anonimizado";

    /** Lo que identificaba al titular, reunido ANTES de neutralizarlo (para encontrar sus huellas en otras tablas). */
    public record Huellas(Integer clubId, Integer personaId, Integer deportistaId, Set<Integer> usuarioIds,
                          Set<Integer> acudienteIds, Set<String> correos, Set<String> telefonos,
                          Set<String> documentos) {
    }

    public record Resultado(int filasBorradas, int filasNeutralizadas) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public AnonimizacionRestosService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Resultado limpiar(Huellas h) {
        int borradas = 0;
        int neutralizadas = 0;
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("club", h.clubId()).addValue("persona", h.personaId()).addValue("dep", h.deportistaId())
                .addValue("usuarios", ids(h.usuarioIds())).addValue("acudientes", ids(h.acudienteIds()))
                .addValue("correos", minusculas(h.correos())).addValue("telefonos", lista(h.telefonos()))
                .addValue("destinos", destinos(h)).addValue("documentos", lista(h.documentos()))
                .addValue("neutro", NEUTRO);

        // Ids de registros que se van a borrar: sus copias en auditoria tambien se vacian.
        List<Integer> contactos = jdbc.queryForList(
                "SELECT id FROM contactos_emergencia WHERE club_id = :club AND persona_id = :persona", p, Integer.class);
        List<Integer> lesiones = jdbc.queryForList(
                "SELECT id FROM lesiones WHERE club_id = :club AND deportista_id = :dep", p, Integer.class);
        List<Integer> documentos = jdbc.queryForList(
                "SELECT id FROM documentos_deportista WHERE club_id = :club AND deportista_id = :dep", p, Integer.class);

        // --- Se borra: salud, contactos y notas sin deber de conservacion
        borradas += jdbc.update("DELETE FROM contactos_emergencia WHERE club_id = :club AND persona_id = :persona", p);
        borradas += jdbc.update("DELETE FROM lesion_seguimientos WHERE club_id = :club AND lesion_id IN "
                + "(SELECT id FROM lesiones WHERE club_id = :club AND deportista_id = :dep)", p);
        borradas += jdbc.update("DELETE FROM lesiones WHERE club_id = :club AND deportista_id = :dep", p);
        borradas += jdbc.update("DELETE FROM documentos_deportista WHERE club_id = :club AND deportista_id = :dep", p);
        borradas += jdbc.update("DELETE FROM ficha_habilidades_declaradas WHERE club_id = :club AND deportista_id = :dep", p);
        borradas += jdbc.update("DELETE FROM fichas_deportivas WHERE club_id = :club AND deportista_id = :dep", p);
        if (!h.usuarioIds().isEmpty()) {
            borradas += jdbc.update("DELETE FROM notificaciones WHERE club_id = :club AND usuario_id IN (:usuarios)", p);
        }

        // --- Se neutraliza: el registro se conserva (trazabilidad), sin datos de la persona
        neutralizadas += jdbc.update("UPDATE solicitudes_titular SET solicitante_nombre = :neutro, solicitante_documento = NULL, "
                + "solicitante_contacto = NULL, descripcion = '(contenido eliminado por anonimizacion)', "
                + "respuesta = CASE WHEN respuesta IS NULL THEN NULL ELSE '(contenido eliminado por anonimizacion)' END "
                + "WHERE club_id = :club AND persona_id = :persona", p);
        if (!h.correos().isEmpty()) {
            neutralizadas += jdbc.update("UPDATE interesados SET contacto_nombre = :neutro, "
                    + "contacto_correo = CONCAT('anonimizado-', id, '@anonimizado.invalid'), contacto_telefono = '-', "
                    + "deportista_nombre = :neutro, deportista_nacimiento = MAKEDATE(YEAR(deportista_nacimiento), 1), "
                    + "experiencia = NULL, mensaje = NULL, notas = NULL, ip = NULL "
                    + "WHERE club_id = :club AND LOWER(contacto_correo) IN (:correos)", p);
            neutralizadas += jdbc.update("UPDATE preregistros SET nombre = :neutro, "
                    + "correo = CONCAT('anonimizado-', id, '@anonimizado.invalid'), telefono = NULL, mensaje = NULL, "
                    + "datos_json = NULL, ip = NULL, notas = NULL "
                    + "WHERE club_id = :club AND LOWER(correo) IN (:correos)", p);
        }
        if (!destinos(h).isEmpty()) {
            neutralizadas += jdbc.update("UPDATE comunicado_envios SET destino = 'anonimizado', detalle = NULL "
                    + "WHERE club_id = :club AND destino IN (:destinos)", p);
        }
        // Viajes: el acompanante (padre, madre...) que viajo con el titular se encuentra por su documento.
        if (!h.documentos().isEmpty()) {
            neutralizadas += jdbc.update("UPDATE viaje_participantes SET acompanante_nombre = 'Acompanante anonimizado', "
                    + "acompanante_documento = NULL WHERE club_id = :club AND acompanante_documento IN (:documentos)", p);
        }
        // Accesos: por usuario o por el correo con el que intentaron entrar.
        neutralizadas += jdbc.update("UPDATE log_acceso SET email_intento = 'anonimizado', ip_origen = NULL, detalle = NULL "
                + "WHERE club_id = :club AND (usuario_id IN (:usuarios) OR LOWER(email_intento) IN (:correos))", p);
        // Auditoria: se conserva quien hizo que y cuando, pero no el contenido (JSON de la entidad) ni la IP.
        neutralizadas += jdbc.update("UPDATE auditoria SET valores_anteriores = NULL, nuevos_valores = NULL "
                + "WHERE club_id = :club AND ((tabla_afectada = 'personas' AND registro_id = :persona) "
                + "OR (tabla_afectada = 'deportistas' AND registro_id = :dep) "
                + "OR (tabla_afectada = 'usuarios' AND registro_id IN (:usuarios)) "
                + "OR (tabla_afectada = 'acudientes' AND registro_id IN (:acudientes)))", p);
        neutralizadas += jdbc.update("UPDATE auditoria SET ip_usuario = NULL "
                + "WHERE club_id = :club AND usuario_id IN (:usuarios)", p);
        neutralizadas += vaciarAuditoria("contactos_emergencia", contactos, p);
        neutralizadas += vaciarAuditoria("lesiones", lesiones, p);
        neutralizadas += vaciarAuditoria("documentos_deportista", documentos, p);
        return new Resultado(borradas, neutralizadas);
    }

    private int vaciarAuditoria(String tabla, List<Integer> registros, MapSqlParameterSource base) {
        if (registros.isEmpty()) {
            return 0;
        }
        MapSqlParameterSource p = new MapSqlParameterSource(base.getValues())
                .addValue("tabla", tabla).addValue("registros", registros);
        return jdbc.update("UPDATE auditoria SET valores_anteriores = NULL, nuevos_valores = NULL "
                + "WHERE club_id = :club AND tabla_afectada = :tabla AND registro_id IN (:registros)", p);
    }

    /** Correos y telefonos (con y sin indicativo 57) a los que pudo haberse enviado un comunicado. */
    private static List<String> destinos(Huellas h) {
        List<String> d = new ArrayList<>(minusculas(h.correos()));
        for (String t : h.telefonos()) {
            String digitos = t == null ? "" : t.replaceAll("\\D", "");
            if (digitos.isEmpty()) {
                continue;
            }
            d.add(t);
            d.add(digitos);
            if (digitos.length() == 10) {
                d.add("57" + digitos);
            }
        }
        return d.stream().distinct().toList();
    }

    // IN () vacio es SQL invalido: una lista sin elementos se reemplaza por un valor que no existe.
    private static List<Integer> ids(Set<Integer> s) {
        return s.isEmpty() ? List.of(-1) : new ArrayList<>(s);
    }

    private static List<String> lista(Set<String> s) {
        return s.isEmpty() ? List.of("") : new ArrayList<>(s);
    }

    private static List<String> minusculas(Set<String> s) {
        return s.isEmpty() ? List.of("") : s.stream().filter(x -> x != null).map(String::toLowerCase).toList();
    }
}
