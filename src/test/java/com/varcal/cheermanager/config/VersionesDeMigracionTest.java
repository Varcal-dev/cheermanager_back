package com.varcal.cheermanager.config;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Dos migraciones con el mismo numero impiden arrancar la aplicacion ("Found more than one migration with version"),
 * y ninguna otra prueba arranca Flyway. Pasa cuando dos ramas toman a la vez el siguiente numero libre.
 */
class VersionesDeMigracionTest {

    private static final Path MIGRACIONES = Path.of("src/main/resources/db/migration");
    private static final Pattern VERSIONADA = Pattern.compile("V(\\d+(?:[._]\\d+)*)__.+\\.sql");

    @Test
    void cadaVersionLaUsaUnSoloArchivo() throws IOException {
        List<String> nombres;
        try (Stream<Path> rutas = Files.walk(MIGRACIONES)) {
            nombres = rutas.filter(Files::isRegularFile).map(p -> p.getFileName().toString()).sorted().toList();
        }
        assertFalse(nombres.isEmpty(), "No se encontraron migraciones en " + MIGRACIONES);
        assertEquals(List.of(), repetidas(nombres), "Versiones de Flyway repetidas: renumera la mas nueva");
    }

    /** Un nombre que no cumple el formato no lo aplicaria Flyway: la migracion se perderia sin avisar. */
    @Test
    void todosLosSqlTienenNombreDeMigracion() throws IOException {
        try (Stream<Path> rutas = Files.walk(MIGRACIONES)) {
            List<String> raros = rutas.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".sql") && !n.startsWith("R__") && !VERSIONADA.matcher(n).matches())
                    .sorted().toList();
            assertEquals(List.of(), raros, "Nombres que Flyway ignora (formato esperado: V<numero>__<texto>.sql)");
        }
    }

    @Test
    void detectaLaMismaVersionEscritaDeOtraForma() {
        assertEquals(List.of("49: V49__a.sql, V049__b.sql"),
                repetidas(List.of("V49__a.sql", "V50__c.sql", "V049__b.sql")));
        assertEquals(List.of(), repetidas(List.of("V4__a.sql", "V4_1__b.sql", "V41__c.sql")));
    }

    private static List<String> repetidas(List<String> nombres) {
        Map<String, List<String>> porVersion = new LinkedHashMap<>();
        for (String nombre : nombres) {
            Matcher m = VERSIONADA.matcher(nombre);
            if (m.matches()) {
                porVersion.computeIfAbsent(normalizar(m.group(1)), k -> new ArrayList<>()).add(nombre);
            }
        }
        return porVersion.entrySet().stream().filter(e -> e.getValue().size() > 1)
                .map(e -> e.getKey() + ": " + String.join(", ", e.getValue()))
                .toList();
    }

    /** Como Flyway: "049" es 49, "4_1" es 4.1 y "2.0" es 2. */
    private static String normalizar(String version) {
        List<Integer> partes = new ArrayList<>(Arrays.stream(version.split("[._]")).map(Integer::valueOf).toList());
        while (partes.size() > 1 && partes.get(partes.size() - 1) == 0) {
            partes.remove(partes.size() - 1);
        }
        return partes.stream().map(String::valueOf).collect(Collectors.joining("."));
    }
}
