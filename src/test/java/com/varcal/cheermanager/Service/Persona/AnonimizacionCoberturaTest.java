package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/**
 * B1: la anonimizacion no puede quedarse atras cuando alguien agrega una tabla con datos personales. Este test recorre
 * las entidades, detecta las que guardan nombre de persona, correo, telefono, direccion, documento, IP o contacto, y
 * exige que la tabla aparezca en AnonimizacionService/AnonimizacionRestosService o en EXENTAS con su motivo.
 */
class AnonimizacionCoberturaTest {

    private static final Path MODELOS = Path.of("src/main/java/com/varcal/cheermanager/Models");
    private static final Path SERVICIOS = Path.of("src/main/java/com/varcal/cheermanager/Service/Persona");
    // 'nombre' a secas es casi siempre el de un catalogo (nivel, sede, plan): solo cuentan columnas que lo dicen.
    private static final Pattern PERSONAL = Pattern.compile(
            "(apellid|correo|email|telefono|celular|direccion|documento|(^|_)ip(_|$)|ip_origen|contacto|nombre_comprador|"
                    + "acompanante_nombre|solicitante_nombre)", Pattern.CASE_INSENSITIVE);

    /** Tablas con columnas personales que NO se anonimizan por titular, y por que. */
    static final Map<String, String> EXENTAS = Map.ofEntries(
            Map.entry("aceptaciones_legales", "Evidencia de la aceptacion de terminos: se conserva por deber legal."),
            Map.entry("terceros", "Proveedores y contrapartes del club (no titulares deportistas); se gestionan aparte."),
            Map.entry("facturacion_config", "Datos del club como empresa, no de un titular."),
            Map.entry("sedes", "Direccion de las sedes del club."),
            Map.entry("clubes", "Datos del club."),
            Map.entry("convenios", "Empresas con convenio."),
            Map.entry("recordatorios_config", "Configuracion de canales del club."),
            Map.entry("ventas", "Se anonimiza por entidad (VentaRepository) dentro de AnonimizacionService."),
            Map.entry("personas", "Se anonimiza por entidad (PersonaRepository) dentro de AnonimizacionService."),
            Map.entry("acudientes", "Se anonimiza por entidad (AcudienteRepository) dentro de AnonimizacionService."),
            Map.entry("usuarios", "Se neutraliza por entidad (UserRepository) dentro de AnonimizacionService."),
            Map.entry("consentimientos", "Evidencia de la autorizacion: se conserva sin datos adicionales de contacto."),
            Map.entry("certificaciones_entrenador", "Personal del club (entrenadores), fuera de la anonimizacion de deportistas."),
            Map.entry("vinculos_personal", "Personal del club, no deportistas."),
            Map.entry("soportes", "Soportes contables (nombre de archivo): no identifican a un titular."),
            Map.entry("anonimizaciones", "Constancia de la propia anonimizacion, sin datos personales."));

    @Test
    void todaTablaConDatosPersonalesEstaCubiertaOExentaConMotivo() throws IOException {
        String cobertura = Files.readString(SERVICIOS.resolve("AnonimizacionService.java"))
                + Files.readString(SERVICIOS.resolve("AnonimizacionRestosService.java"));
        List<String> sinCubrir = new ArrayList<>();
        Set<String> exentasUsadas = new java.util.HashSet<>();
        try (Stream<Path> s = Files.walk(MODELOS)) {
            for (Path f : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                String src = Files.readString(f);
                Matcher t = Pattern.compile("@Table\\s*\\(\\s*name\\s*=\\s*\"(\\w+)\"").matcher(src);
                if (!t.find()) {
                    continue;
                }
                String tabla = t.group(1);
                List<String> personales = columnasPersonales(src);
                if (personales.isEmpty()) {
                    continue;
                }
                if (cobertura.contains(tabla)) {
                    continue;
                }
                if (EXENTAS.containsKey(tabla)) {
                    exentasUsadas.add(tabla);
                    continue;
                }
                sinCubrir.add(tabla + " " + personales);
            }
        }
        assertTrue(sinCubrir.isEmpty(), "Tablas con datos personales que la anonimizacion no cubre (agregalas a "
                + "AnonimizacionRestosService o a EXENTAS con su motivo):\n  " + String.join("\n  ", sinCubrir));
    }

    private static List<String> columnasPersonales(String src) {
        List<String> r = new ArrayList<>();
        Matcher m = Pattern.compile("(?:@Column\\s*(?:\\(([^)]*)\\))?\\s*)?(?:@\\w+(?:\\([^)]*\\))?\\s*)*private\\s+[\\w<>.\\[\\]]+\\s+(\\w+)\\s*[;=]")
                .matcher(src);
        while (m.find()) {
            String attrs = m.group(1) == null ? "" : m.group(1);
            Matcher n = Pattern.compile("name\\s*=\\s*\"(\\w+)\"").matcher(attrs);
            String col = n.find() ? n.group(1) : m.group(2);
            if (PERSONAL.matcher(col).find()) {
                r.add(col);
            }
        }
        return r;
    }

    @Test
    void cadaSentenciaDelServicioFiltraPorClub() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), ArgumentMatchers.<Class<Integer>>any()))
                .thenReturn(List.of(7));
        when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        new AnonimizacionRestosService(jdbc).limpiar(new AnonimizacionRestosService.Huellas(2, 10, 20, Set.of(5),
                Set.of(8), Set.of("ana@mail.co"), Set.of("3001234567"), Set.of("123")));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.atLeastOnce()).update(sql.capture(), any(SqlParameterSource.class));
        List<String> todas = sql.getAllValues();
        for (String s : todas) {
            assertTrue(s.contains("club_id = :club"), "falta el filtro de club en: " + s);
        }
        String junto = String.join("\n", todas);
        for (String tabla : List.of("contactos_emergencia", "lesiones", "lesion_seguimientos", "documentos_deportista",
                "fichas_deportivas", "notificaciones", "solicitudes_titular", "interesados", "preregistros",
                "comunicado_envios", "viaje_participantes", "log_acceso", "auditoria")) {
            assertTrue(junto.contains(tabla), "la anonimizacion no toca " + tabla);
        }
        assertEquals(todas.size(), todas.stream().filter(x -> x.startsWith("DELETE") || x.startsWith("UPDATE")).count());
    }
}
