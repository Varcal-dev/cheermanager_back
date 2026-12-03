
package com.varcal.cheermanager.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Utils.RequiresPermission;

/**
 * Verifica que cada permiso utilizado en @RequiresPermission
 * exista en alguna migracion Flyway.
 *
 * Si un permiso no existe, el endpoint puede devolver 403
 * incluso al administrador.
 *
 * Esta prueba detecta inconsistencias como:
 * "ASIGNAR_PERMISO" (codigo) vs "asignar_permiso" (datos).
 */
class PermisosContraMigracionesTest {

    private static final Path MIGRACIONES = Path.of(
            System.getProperty("user.dir"),
            "src/main/resources/db/migration");

    private static final Pattern VERSIONADA =
            Pattern.compile("V(\\d+)__.+\\.sql");

    private static final Pattern INSERT_PERMISOS =
            Pattern.compile(
                    "INSERT\\s+(?:IGNORE\\s+)?INTO\\s+permisos\\s*"
                    + "\\(nombre\\)\\s*VALUES(.*?);",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern NOMBRE_PERMISO =
            Pattern.compile("\\('([^']+)'\\)");

    private static int version(Path archivo) {
        Matcher matcher = VERSIONADA.matcher(
                archivo.getFileName().toString());

        return matcher.matches()
                ? Integer.parseInt(matcher.group(1))
                : Integer.MAX_VALUE;
    }

    /**
     * Lee los permisos declarados en todas las migraciones Flyway.
     *
     * El mapa origenesPorPermiso relaciona cada permiso con los
     * archivos SQL donde fue declarado.
     */
    private static Set<String> permisosDeLosDatos(
            Map<String, List<String>> origenesPorPermiso)
            throws Exception {

        List<Path> archivos;

        try (Stream<Path> rutas = Files.list(MIGRACIONES)) {
            archivos = rutas
                    .filter(p -> VERSIONADA.matcher(
                            p.getFileName().toString()).matches())
                    .sorted(Comparator.comparingInt(
                            PermisosContraMigracionesTest::version))
                    .toList();
        }

        assertFalse(
                archivos.isEmpty(),
                "No se encontraron migraciones Flyway");

        assertTrue(
                archivos.stream().anyMatch(p -> version(p) == 2),
                "Falta la migracion V2");

        // Flyway no permite dos migraciones con la misma version.
        Set<Integer> versiones = new HashSet<>();

        for (Path archivo : archivos) {
            int v = version(archivo);

            assertTrue(
                    versiones.add(v),
                    "Version Flyway duplicada: V" + v);
        }

        Set<String> nombres = new HashSet<>();

        origenesPorPermiso.clear();

        for (Path archivo : archivos) {

            String sql = Files.readString(
                    archivo,
                    StandardCharsets.UTF_8);

            // Elimina comentarios SQL de una sola linea.
            // Se evita que un punto y coma dentro de un comentario
            // corte prematuramente el bloque INSERT.
            sql = sql.replaceAll("(?m)--[^\\n]*", "");

            String origen = archivo.getFileName().toString();

            Matcher bloque = INSERT_PERMISOS.matcher(sql);

            while (bloque.find()) {

                Matcher matcherNombre =
                        NOMBRE_PERMISO.matcher(bloque.group(1));

                while (matcherNombre.find()) {

                    String nombre = matcherNombre.group(1);

                    nombres.add(nombre);

                    origenesPorPermiso
                            .computeIfAbsent(
                                    nombre,
                                    key -> new ArrayList<>())
                            .add(origen);
                }
            }
        }

        return nombres;
    }

    /**
     * Obtiene los permisos utilizados en metodos de controladores REST.
     *
     * Cada permiso se relaciona con los endpoints que lo utilizan,
     * para facilitar el diagnostico cuando falta en las migraciones.
     */
    private static Map<String, List<String>>
            permisosUsadosEnCodigo() throws Exception {

        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);

        scanner.addIncludeFilter(
                new AnnotationTypeFilter(RestController.class));

        Map<String, List<String>> usados =
                new LinkedHashMap<>();

        for (BeanDefinition bd :
                scanner.findCandidateComponents(
                        "com.varcal.cheermanager")) {

            Class<?> clase =
                    Class.forName(bd.getBeanClassName());

            for (Method metodo : clase.getDeclaredMethods()) {

                if (!AnnotatedElementUtils.hasAnnotation(
                        metodo, RequestMapping.class)) {
                    continue;
                }

                RequiresPermission rp =
                        AnnotatedElementUtils.findMergedAnnotation(
                                metodo,
                                RequiresPermission.class);

                if (rp == null) {
                    continue;
                }

                String permiso = rp.value();

                String endpoint =
                        clase.getSimpleName()
                        + "."
                        + metodo.getName()
                        + "()";

                usados.computeIfAbsent(
                        permiso,
                        key -> new ArrayList<>())
                        .add(endpoint);
            }
        }

        return usados;
    }

    /**
     * Busca una posible coincidencia ignorando mayusculas/minusculas.
     * No corrige automaticamente el permiso.
     */
    private static String posibleCoincidencia(
            String permiso,
            Set<String> permisosEnDatos) {

        String normalizado =
                permiso.toLowerCase(Locale.ROOT);

        for (String existente : permisosEnDatos) {

            if (existente.toLowerCase(Locale.ROOT)
                    .equals(normalizado)) {
                return existente;
            }
        }

        return null;
    }

    @Test
    void todoPermisoUsadoEnCodigoExisteEnAlgunaMigracion()
            throws Exception {

        Map<String, List<String>> usados =
                permisosUsadosEnCodigo();

        Map<String, List<String>> origenesPorPermiso =
                new LinkedHashMap<>();

        Set<String> enDatos =
                permisosDeLosDatos(origenesPorPermiso);

        assertFalse(
                enDatos.isEmpty(),
                "No se pudieron leer permisos de las migraciones");

        List<String> faltan = new ArrayList<>();

        for (String permiso : usados.keySet()) {

            if (!enDatos.contains(permiso)) {
                faltan.add(permiso);
            }
        }

        StringBuilder mensaje = new StringBuilder();

        for (String permiso : faltan) {

            mensaje.append("\n- ")
                    .append(permiso)
                    .append("\n  Usado en: ")
                    .append(usados.get(permiso));

            String similar =
                    posibleCoincidencia(permiso, enDatos);

            if (similar != null) {

                mensaje.append("\n  Posible coincidencia: ")
                        .append(similar);

                mensaje.append("\n  Declarado en: ")
                        .append(origenesPorPermiso.get(similar));
            }
        }

        assertTrue(
                faltan.isEmpty(),
                "Permisos usados en codigo que no existen "
                + "en ninguna migracion:"
                + mensaje);
    }
}
