package com.varcal.cheermanager.Tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * B-3: el aislamiento entre clubes de las consultas JPA/HQL depende de que CADA entidad de club lleve
 * {@code @TenantId}. Si alguien crea una entidad nueva y olvida la anotacion, nada falla: esa entidad devuelve y
 * modifica datos de todos los clubes. {@link SqlConClubIdTest} vigila el SQL nativo pero deduce las tablas de club a
 * partir de las entidades que YA tienen la anotacion, asi que no ve ese olvido.
 *
 * <p>Este test recorre el codigo fuente y las migraciones (sin Spring ni base de datos, corre en cualquier maquina) y
 * exige, para toda entidad {@code @Entity}:
 * <ol>
 *   <li>Si su tabla tiene la columna {@code club_id} (en un CREATE TABLE o en un ALTER TABLE ... ADD club_id), debe
 *       llevar {@code @TenantId}, salvo que sea una entidad de PLATAFORMA declarada en {@link #PLATAFORMA}.</li>
 *   <li>Si NO lleva {@code @TenantId}, debe estar declarada de forma explicita en {@link #PLATAFORMA} o en
 *       {@link #GLOBALES}. Asi, una entidad nueva que olvide a la vez {@code club_id} y la anotacion tambien falla y
 *       obliga a decidir si de verdad es global.</li>
 *   <li>Una entrada de esas listas que ya no corresponde a ninguna entidad (o que ahora lleva la anotacion) tambien
 *       falla, para que no se llenen de basura.</li>
 * </ol>
 */
class EntidadesDeClubTest {

    private static final Path JAVA = Path.of("src/main/java");
    private static final Path MIGRACIONES = Path.of("src/main/resources/db/migration");
    private static final String TENANT_ID = "org.hibernate.annotations.TenantId";

    /** Entidades que llevan club_id como DATO pero que NO se filtran por club (clase simple + motivo). */
    static final Map<String, String> PLATAFORMA = Map.of(
            "SuscripcionPago",
            "Cobro de la suscripcion de un club: tabla de plataforma que solo lee el superadmin (gestionar_clubes).");

    /** Entidades globales: no pertenecen a ningun club y su tabla no tiene club_id (clase simple + motivo). */
    static final Map<String, String> GLOBALES = globales();

    private static Map<String, String> globales() {
        Map<String, String> m = new TreeMap<>();
        String catalogo = "Catalogo global compartido por todos los clubes.";
        for (String c : List.of("Genero", "EstadoPersona", "EstadoAsistencia", "DiaSemana", "TipoGrupo",
                "EstadoCategoriaNivel", "TipoCategoria", "TipoEvento", "MetodoPago", "TipoPago", "EstadoObjetivo",
                "HabilidadCatalogo")) {
            m.put(c, catalogo);
        }
        String rutina = "Reglamento de rutina de competencia: catalogo global de la plataforma.";
        for (String c : List.of("NivelCompetencia", "SubCriterioRubrica", "DriverSubCriterio", "EscalonDriverNivel",
                "TablaCantidadNivel", "TopeDriverNivel", "TopeSeccionNivel")) {
            m.put(c, rutina);
        }
        m.put("Club", "Es el propio club: no pertenece a un club, lo identifica.");
        m.put("Permiso", "Catalogo global de permisos de la plataforma.");
        m.put("UsuarioRol", "Tabla de union usuario-rol: el club se hereda del usuario y del rol, ambos con filtro.");
        m.put("PlanSaas", "Planes comerciales de la plataforma, iguales para todos los clubes.");
        return m;
    }

    /** Una entidad leida del codigo fuente. */
    record Entidad(String clase, String tabla, boolean conTenantId) {
    }

    // ---------------------------------------------------------------- pruebas

    @Test
    void todaEntidadDeClubLlevaTenantIdYlasDemasEstanDeclaradas() throws IOException {
        List<Entidad> entidades = entidades();
        Set<String> tablasConClubId = tablasConClubId();

        List<String> problemas = analizar(entidades, tablasConClubId, PLATAFORMA, GLOBALES);

        assertTrue(problemas.isEmpty(), "Entidades sin aislamiento por club o sin declarar:\n - "
                + String.join("\n - ", problemas));
    }

    @Test
    void elEscanerVeLasEntidadesReales() throws IOException {
        List<Entidad> entidades = entidades();
        long conTenant = entidades.stream().filter(Entidad::conTenantId).count();
        assertTrue(entidades.size() >= 100, "Esperaba >= 100 entidades y encontre " + entidades.size());
        assertTrue(conTenant >= 90, "Esperaba >= 90 entidades con @TenantId y encontre " + conTenant);
        assertTrue(tablasConClubId().containsAll(Set.of("personas", "deportistas", "facturas", "pagos")));
    }

    @Test
    void detectaLosTresErroresQueDebeAtrapar() {
        Set<String> tablasConClubId = Set.of("pedidos", "suscripciones_pagos");
        Map<String, String> plataforma = Map.of("SuscripcionPago", "motivo");
        Map<String, String> globales = Map.of("Genero", "motivo");

        // 1. entidad con club_id en su tabla pero sin @TenantId (el olvido que motiva esta prueba)
        List<String> a = analizar(conListadas(new Entidad("Pedido", "pedidos", false)), tablasConClubId, plataforma,
                globales);
        assertEquals(1, a.size(), a.toString());
        assertTrue(a.get(0).contains("Pedido") && a.get(0).contains("club_id"), a.get(0));

        // 2. entidad nueva sin @TenantId y sin declarar (olvido de club_id Y de la anotacion)
        List<String> b = analizar(conListadas(new Entidad("Rifa", "rifas", false)), tablasConClubId, plataforma,
                globales);
        assertEquals(1, b.size(), b.toString());
        assertTrue(b.get(0).contains("Rifa"), b.get(0));

        // 3. entradas de las listas que ya no corresponden a nada
        List<String> c = analizar(List.of(new Entidad("Pedido", "pedidos", true)), tablasConClubId, plataforma,
                globales);
        assertEquals(2, c.size(), c.toString());
    }

    @Test
    void aceptaLoCorrecto() {
        Set<String> tablasConClubId = Set.of("pedidos", "suscripciones_pagos");
        Map<String, String> plataforma = Map.of("SuscripcionPago", "motivo");
        Map<String, String> globales = Map.of("Genero", "motivo");
        List<Entidad> bien = List.of(
                new Entidad("Pedido", "pedidos", true),
                new Entidad("SuscripcionPago", "suscripciones_pagos", false),
                new Entidad("Genero", "generos", false));
        assertEquals(List.of(), analizar(bien, tablasConClubId, plataforma, globales));
    }

    /** La entidad de prueba junto con las que las listas de prueba declaran, para que no cuenten como obsoletas. */
    private static List<Entidad> conListadas(Entidad nueva) {
        return List.of(nueva, new Entidad("SuscripcionPago", "suscripciones_pagos", false),
                new Entidad("Genero", "generos", false));
    }

    // --------------------------------------------------------------- analisis

    static List<String> analizar(List<Entidad> entidades, Set<String> tablasConClubId,
            Map<String, String> plataforma, Map<String, String> globales) {
        List<String> problemas = new ArrayList<>();
        Set<String> vistas = new TreeSet<>();
        for (Entidad e : entidades) {
            vistas.add(e.clase());
            if (e.conTenantId()) {
                continue;
            }
            boolean esPlataforma = plataforma.containsKey(e.clase());
            boolean esGlobal = globales.containsKey(e.clase());
            if (tablasConClubId.contains(e.tabla()) && !esPlataforma) {
                problemas.add(e.clase() + " (tabla " + e.tabla() + ") tiene club_id y no lleva @TenantId: devolveria "
                        + "y modificaria datos de todos los clubes. Anade @TenantId (o, si de verdad es de "
                        + "plataforma, declarala en PLATAFORMA con su motivo).");
            } else if (!esPlataforma && !esGlobal) {
                problemas.add(e.clase() + " no lleva @TenantId y no esta declarada como global ni de plataforma. "
                        + "Si pertenece a un club, anade club_id y @TenantId; si es global, anadela a GLOBALES con su "
                        + "motivo.");
            }
        }
        Map<String, Entidad> porClase = new TreeMap<>();
        entidades.forEach(e -> porClase.put(e.clase(), e));
        for (String clase : new TreeSet<>(plataforma.keySet())) {
            Entidad e = porClase.get(clase);
            if (e == null || e.conTenantId() || !tablasConClubId.contains(e.tabla())) {
                problemas.add("PLATAFORMA tiene una entrada obsoleta: " + clase
                        + " (ya no existe, ahora lleva @TenantId o su tabla ya no tiene club_id). Quitala.");
            }
        }
        for (String clase : new TreeSet<>(globales.keySet())) {
            Entidad e = porClase.get(clase);
            if (e == null || e.conTenantId()) {
                problemas.add("GLOBALES tiene una entrada obsoleta: " + clase
                        + " (ya no existe o ahora lleva @TenantId). Quitala.");
            }
        }
        return problemas;
    }

    // ---------------------------------------------------------------- escaner

    static List<Entidad> entidades() throws IOException {
        List<Entidad> lista = new ArrayList<>();
        Pattern entity = Pattern.compile("@Entity\\b");
        Pattern tabla = Pattern.compile("@Table\\s*\\(\\s*name\\s*=\\s*\"(\\w+)\"");
        Pattern clase = Pattern.compile("public\\s+(?:class|enum)\\s+(\\w+)");
        try (Stream<Path> archivos = Files.walk(JAVA)) {
            for (Path p : (Iterable<Path>) archivos.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String s = Files.readString(p);
                if (!entity.matcher(s).find()) {
                    continue;
                }
                Matcher c = clase.matcher(s);
                if (!c.find()) {
                    continue;
                }
                Matcher t = tabla.matcher(s);
                String nombreTabla = t.find() ? t.group(1)
                        : c.group(1).replaceAll("(?<!^)([A-Z])", "_$1").toLowerCase();
                lista.add(new Entidad(c.group(1), nombreTabla, s.contains(TENANT_ID)));
            }
        }
        return lista;
    }

    /** Tablas con columna club_id segun las migraciones: en su CREATE TABLE o con ALTER TABLE ... ADD club_id. */
    static Set<String> tablasConClubId() throws IOException {
        Set<String> tablas = new TreeSet<>();
        Pattern clubId = Pattern.compile("\\bclub_id\\b", Pattern.CASE_INSENSITIVE);
        Pattern create = Pattern.compile(
                "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?`?(\\w+)`?\\s*\\((.*?)\\n\\)\\s*(?:ENGINE|;)",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        Pattern alter = Pattern.compile("ALTER\\s+TABLE\\s+`?(\\w+)`?\\s+(.*?);",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        Pattern agrega = Pattern.compile("ADD\\s+(?:COLUMN\\s+)?`?club_id\\b", Pattern.CASE_INSENSITIVE);
        try (Stream<Path> migraciones = Files.list(MIGRACIONES)) {
            for (Path p : (Iterable<Path>) migraciones.filter(f -> f.toString().endsWith(".sql"))::iterator) {
                String sql = Files.readString(p);
                Matcher m = create.matcher(sql);
                while (m.find()) {
                    if (clubId.matcher(m.group(2)).find()) {
                        tablas.add(m.group(1));
                    }
                }
                Matcher a = alter.matcher(sql);
                while (a.find()) {
                    if (agrega.matcher(a.group(2)).find()) {
                        tablas.add(a.group(1));
                    }
                }
            }
        }
        assertFalse(tablas.isEmpty(), "No encontre ninguna tabla con club_id en las migraciones");
        return tablas;
    }
}
