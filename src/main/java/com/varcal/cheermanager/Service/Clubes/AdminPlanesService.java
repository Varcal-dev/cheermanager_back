package com.varcal.cheermanager.Service.Clubes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Clubes.Club;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;

/**
 * Administracion de planes comerciales desde la pantalla del superadmin: precios, cupos, paquetes de deportistas,
 * funciones por plan y excepciones por club. Todo es dato de PLATAFORMA (sin club_id), por eso se usa SQL directo.
 *
 * Cambios de precio y a quien afectan ({@link Alcance}):
 *  - TODOS: el precio nuevo rige para todos los clubes del plan en su proximo cobro (los que tienen precio pactado
 *    lo conservan: lo acordado con un club no lo cambia un ajuste de lista).
 *  - NUEVOS: los clubes que ya estan en el plan conservan el precio anterior (se les congela como precio pactado).
 *  - PERSONALIZADO: solo los clubes elegidos pasan al precio nuevo (si tenian precio pactado se les quita); los
 *    demas conservan el anterior.
 * Los paquetes funcionan igual, congelando el precio en la asignacion vigente (precio_acordado).
 * Todo cambio queda en historial_tarifas.
 */
@Service
public class AdminPlanesService {

    public static final String TODOS = "TODOS";
    public static final String NUEVOS = "NUEVOS";
    public static final String PERSONALIZADO = "PERSONALIZADO";

    private static final Pattern CODIGO = Pattern.compile("[a-z0-9_]{2,30}");

    public record Alcance(String tipo, List<Integer> clubIds) {
    }

    public record PaqueteAdmin(Integer id, String nombre, int deportistasExtra, BigDecimal precioMensual,
            boolean activo, int clubesConElPaquete) {
    }

    public record PlanAdmin(Integer id, String codigo, String nombre, Integer maxDeportistas, BigDecimal precioMensual,
            int maxPaquetes, int diasSoloLectura, boolean activo, int orden, int clubes, List<PaqueteAdmin> paquetes) {
    }

    public record PlanRequest(String codigo, String nombre, Integer maxDeportistas, Boolean sinLimite,
            BigDecimal precioMensual, Integer maxPaquetes, Integer diasSoloLectura, Boolean activo, Integer orden,
            Integer copiarFuncionesDePlanId, Alcance alcance) {
    }

    public record PaqueteRequest(String nombre, Integer deportistasExtra, BigDecimal precioMensual, Boolean activo,
            Alcance alcance) {
    }

    public record PlanColumna(Integer id, String codigo, String nombre, int clubes) {
    }

    public record FilaFuncion(String codigo, String nombre, String descripcion, boolean disponible,
            Set<Integer> planesQueLaTraen) {
    }

    public record Matriz(List<PlanColumna> planes, List<FilaFuncion> funciones) {
    }

    public record CambioFuncion(int clubesAfectados, Matriz matriz) {
    }

    public record FilaExcepcion(String codigo, String nombre, boolean delPlan, Boolean excepcion, String motivo,
            boolean efectiva) {
    }

    private final JdbcTemplate jdbc;
    private final TenantLookupRepository lookup;
    private final PaquetesService paquetes;
    private final FuncionesService funciones;
    private final HistorialTarifasService historial;

    public AdminPlanesService(JdbcTemplate jdbc, TenantLookupRepository lookup, PaquetesService paquetes,
            FuncionesService funciones, HistorialTarifasService historial) {
        this.jdbc = jdbc;
        this.lookup = lookup;
        this.paquetes = paquetes;
        this.funciones = funciones;
        this.historial = historial;
    }

    // ------------------------------------------------------------------ puro (probado sin base de datos)

    /** true si el valor cambia (null y 0 no son lo mismo; 100 y 100,00 si). */
    public static boolean cambio(BigDecimal antes, BigDecimal despues) {
        if (antes == null || despues == null) {
            return antes != despues;
        }
        return antes.compareTo(despues) != 0;
    }

    public static void validarAlcance(Alcance a, Set<Integer> clubesDelPlan) {
        if (a == null || a.tipo() == null) {
            throw new RuntimeException("Indica a quién aplica el cambio de precio: todos, solo nuevos o personalizado");
        }
        switch (a.tipo()) {
            case TODOS, NUEVOS -> {
            }
            case PERSONALIZADO -> {
                if (a.clubIds() == null || a.clubIds().isEmpty()) {
                    throw new RuntimeException("Elige al menos un club para el cambio personalizado");
                }
                for (Integer id : a.clubIds()) {
                    if (!clubesDelPlan.contains(id)) {
                        throw new RuntimeException("El club " + id + " no pertenece a este plan");
                    }
                }
            }
            default -> throw new RuntimeException("Alcance no válido (TODOS, NUEVOS o PERSONALIZADO)");
        }
    }

    /**
     * Clubes (sin precio pactado) a los que hay que congelar el precio anterior: ninguno si el cambio es para todos,
     * todos si es solo para nuevos, y los no elegidos si es personalizado.
     */
    public static List<Integer> aCongelar(Alcance a, List<Integer> clubesSinPactado) {
        return switch (a.tipo()) {
            case TODOS -> List.of();
            case NUEVOS -> List.copyOf(clubesSinPactado);
            default -> clubesSinPactado.stream().filter(id -> !a.clubIds().contains(id)).toList();
        };
    }

    /** Clubes elegidos que tenian un precio pactado y pasan al precio de lista (solo en el cambio personalizado). */
    public static List<Integer> aLiberar(Alcance a, List<Integer> clubesConPactado) {
        if (!PERSONALIZADO.equals(a.tipo())) {
            return List.of();
        }
        return clubesConPactado.stream().filter(a.clubIds()::contains).toList();
    }

    public static void validarPrecio(BigDecimal precio, String que) {
        if (precio.signum() < 0 || precio.scale() > 2 || precio.precision() - precio.scale() > 10) {
            throw new RuntimeException(que + " debe ser un valor positivo, con máximo 2 decimales");
        }
    }

    // ------------------------------------------------------------------ planes

    public List<PlanAdmin> planes() {
        Map<Integer, Integer> clubes = new LinkedHashMap<>();
        jdbc.queryForList("SELECT plan_id, COUNT(*) n FROM clubes WHERE plan_id IS NOT NULL AND id <> ? GROUP BY plan_id",
                Club.PLATAFORMA_ID).forEach(f -> clubes.put(((Number) f.get("plan_id")).intValue(),
                        ((Number) f.get("n")).intValue()));
        Map<Integer, List<PaqueteAdmin>> porPlan = new LinkedHashMap<>();
        for (Map<String, Object> f : jdbc.queryForList(
                "SELECT p.id, p.plan_id, p.nombre, p.deportistas_extra, p.precio_mensual, p.activo, "
                        + "(SELECT COUNT(DISTINCT cp.club_id) FROM clubes_paquetes_deportistas cp WHERE cp.paquete_id = p.id "
                        + "AND (cp.fecha_fin IS NULL OR cp.fecha_fin >= CURRENT_DATE)) clubes "
                        + "FROM paquetes_deportistas_saas p ORDER BY p.plan_id, p.deportistas_extra")) {
            porPlan.computeIfAbsent(((Number) f.get("plan_id")).intValue(), k -> new ArrayList<>())
                    .add(new PaqueteAdmin(((Number) f.get("id")).intValue(), (String) f.get("nombre"),
                            ((Number) f.get("deportistas_extra")).intValue(), (BigDecimal) f.get("precio_mensual"),
                            bool(f.get("activo")), ((Number) f.get("clubes")).intValue()));
        }
        return jdbc.queryForList("SELECT id, codigo, nombre, max_deportistas, precio_mensual, max_paquetes_deportistas, "
                + "dias_solo_lectura_al_bajar, activo, orden FROM planes_saas ORDER BY orden, id").stream()
                .map(f -> {
                    int id = ((Number) f.get("id")).intValue();
                    return new PlanAdmin(id, (String) f.get("codigo"), (String) f.get("nombre"),
                            f.get("max_deportistas") == null ? null : ((Number) f.get("max_deportistas")).intValue(),
                            (BigDecimal) f.get("precio_mensual"), ((Number) f.get("max_paquetes_deportistas")).intValue(),
                            ((Number) f.get("dias_solo_lectura_al_bajar")).intValue(), bool(f.get("activo")),
                            ((Number) f.get("orden")).intValue(), clubes.getOrDefault(id, 0),
                            porPlan.getOrDefault(id, List.of()));
                }).toList();
    }

    @Transactional
    public List<PlanAdmin> crear(PlanRequest req) {
        String codigo = req.codigo() == null ? "" : req.codigo().trim().toLowerCase();
        if (!CODIGO.matcher(codigo).matches()) {
            throw new RuntimeException("El código debe tener de 2 a 30 caracteres: letras minúsculas, números o _");
        }
        if (!jdbc.queryForList("SELECT id FROM planes_saas WHERE codigo = ?", Integer.class, codigo).isEmpty()) {
            throw new RuntimeException("Ya existe un plan con el código " + codigo);
        }
        String nombre = nombre(req.nombre());
        Integer max = Boolean.TRUE.equals(req.sinLimite()) ? null : req.maxDeportistas();
        if (max == null && !Boolean.TRUE.equals(req.sinLimite())) {
            throw new RuntimeException("Indica el máximo de deportistas o marca «sin límite»");
        }
        validarLimite(max);
        if (req.precioMensual() == null) {
            throw new RuntimeException("Indica el precio mensual");
        }
        validarPrecio(req.precioMensual(), "El precio mensual");
        int maxPaq = req.maxPaquetes() == null ? 0 : req.maxPaquetes();
        int dias = req.diasSoloLectura() == null ? 30 : req.diasSoloLectura();
        validarEnteros(maxPaq, dias);
        int orden = req.orden() == null ? siguienteOrden() : req.orden();
        jdbc.update("INSERT INTO planes_saas (codigo, nombre, max_deportistas, precio_mensual, activo, orden, "
                + "max_paquetes_deportistas, dias_solo_lectura_al_bajar) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", codigo, nombre,
                max, req.precioMensual(), !Boolean.FALSE.equals(req.activo()), orden, maxPaq, dias);
        Integer id = jdbc.queryForObject("SELECT id FROM planes_saas WHERE codigo = ?", Integer.class, codigo);
        if (req.copiarFuncionesDePlanId() != null) {
            jdbc.update("INSERT INTO planes_caracteristicas (plan_id, caracteristica, habilitada) "
                    + "SELECT ?, caracteristica, habilitada FROM planes_caracteristicas WHERE plan_id = ?", id,
                    req.copiarFuncionesDePlanId());
        }
        historial.registrar("PLAN", id, nombre, "creado", null, req.precioMensual(), null, "Plan " + codigo);
        funciones.olvidar(0);
        return planes();
    }

    @Transactional
    public List<PlanAdmin> actualizar(int planId, PlanRequest req) {
        Map<String, Object> actual = plan(planId);
        String nombreActual = (String) actual.get("nombre");
        BigDecimal precioAntes = (BigDecimal) actual.get("precio_mensual");
        Integer maxAntes = actual.get("max_deportistas") == null ? null
                : ((Number) actual.get("max_deportistas")).intValue();

        String nombre = req.nombre() == null ? nombreActual : nombre(req.nombre());
        Integer maxNuevo = Boolean.TRUE.equals(req.sinLimite()) ? null
                : req.maxDeportistas() != null ? req.maxDeportistas() : maxAntes;
        validarLimite(maxNuevo);
        if (maxNuevo != null && (maxAntes == null || maxNuevo < maxAntes)) {
            validarQueCabenLosClubes(planId, maxNuevo);
        }
        int maxPaq = req.maxPaquetes() == null ? ((Number) actual.get("max_paquetes_deportistas")).intValue()
                : req.maxPaquetes();
        int dias = req.diasSoloLectura() == null ? ((Number) actual.get("dias_solo_lectura_al_bajar")).intValue()
                : req.diasSoloLectura();
        validarEnteros(maxPaq, dias);
        int orden = req.orden() == null ? ((Number) actual.get("orden")).intValue() : req.orden();
        boolean activo = req.activo() == null ? bool(actual.get("activo")) : req.activo();
        BigDecimal precioNuevo = req.precioMensual() == null ? precioAntes : req.precioMensual();
        boolean cambiaPrecio = req.precioMensual() != null && cambio(precioAntes, precioNuevo);

        if (cambiaPrecio) {
            validarPrecio(precioNuevo, "El precio mensual");
            aplicarCambioDePrecioDelPlan(planId, nombreActual, precioAntes, precioNuevo, req.alcance());
        }
        jdbc.update("UPDATE planes_saas SET nombre = ?, max_deportistas = ?, precio_mensual = ?, activo = ?, orden = ?, "
                + "max_paquetes_deportistas = ?, dias_solo_lectura_al_bajar = ? WHERE id = ?", nombre, maxNuevo,
                precioNuevo, activo, orden, maxPaq, dias, planId);
        String alcance = cambiaPrecio ? req.alcance().tipo() : null;
        if (cambiaPrecio) {
            historial.registrar("PLAN", planId, nombre, "precio_mensual", precioAntes, precioNuevo, alcance, null);
        }
        if (!java.util.Objects.equals(maxAntes, maxNuevo)) {
            historial.registrar("PLAN", planId, nombre, "max_deportistas", maxAntes, maxNuevo, null, null);
        }
        if (maxPaq != ((Number) actual.get("max_paquetes_deportistas")).intValue()) {
            historial.registrar("PLAN", planId, nombre, "max_paquetes", actual.get("max_paquetes_deportistas"), maxPaq,
                    null, null);
        }
        if (activo != bool(actual.get("activo"))) {
            historial.registrar("PLAN", planId, nombre, "activo", bool(actual.get("activo")), activo, null, null);
        }
        funciones.olvidar(0);
        return planes();
    }

    /** Aplica el alcance del cambio de precio del plan: congela el precio anterior en los clubes que no lo reciben. */
    private void aplicarCambioDePrecioDelPlan(int planId, String planNombre, BigDecimal antes, BigDecimal despues,
            Alcance alcance) {
        List<Map<String, Object>> clubes = jdbc.queryForList(
                "SELECT id, nombre, precio_pactado FROM clubes WHERE plan_id = ? AND id <> ?", planId, Club.PLATAFORMA_ID);
        Set<Integer> ids = new HashSet<>();
        List<Integer> sinPactado = new ArrayList<>();
        List<Integer> conPactado = new ArrayList<>();
        Map<Integer, String> nombres = new LinkedHashMap<>();
        for (Map<String, Object> c : clubes) {
            int id = ((Number) c.get("id")).intValue();
            ids.add(id);
            nombres.put(id, (String) c.get("nombre"));
            (c.get("precio_pactado") == null ? sinPactado : conPactado).add(id);
        }
        validarAlcance(alcance, ids);
        if (antes != null) {
            for (Integer id : aCongelar(alcance, sinPactado)) {
                jdbc.update("UPDATE clubes SET precio_pactado = ? WHERE id = ?", antes, id);
                historial.registrar("CLUB", id, nombres.get(id), "precio_pactado", null, antes, alcance.tipo(),
                        "Conserva el precio anterior del plan " + planNombre);
            }
        }
        for (Integer id : aLiberar(alcance, conPactado)) {
            BigDecimal pactado = jdbc.queryForObject("SELECT precio_pactado FROM clubes WHERE id = ?", BigDecimal.class, id);
            jdbc.update("UPDATE clubes SET precio_pactado = NULL WHERE id = ?", id);
            historial.registrar("CLUB", id, nombres.get(id), "precio_pactado", pactado, null, alcance.tipo(),
                    "Pasa al precio de lista del plan " + planNombre);
        }
    }

    // ------------------------------------------------------------------ paquetes de deportistas

    @Transactional
    public List<PlanAdmin> crearPaquete(int planId, PaqueteRequest req) {
        Map<String, Object> plan = plan(planId);
        String nombre = nombre(req.nombre());
        if (req.deportistasExtra() == null || req.deportistasExtra() < 1 || req.deportistasExtra() > 10000) {
            throw new RuntimeException("Los deportistas extra del paquete deben estar entre 1 y 10000");
        }
        if (req.precioMensual() == null) {
            throw new RuntimeException("Indica el precio mensual del paquete");
        }
        validarPrecio(req.precioMensual(), "El precio del paquete");
        if (!jdbc.queryForList("SELECT id FROM paquetes_deportistas_saas WHERE plan_id = ? AND deportistas_extra = ?",
                Integer.class, planId, req.deportistasExtra()).isEmpty()) {
            throw new RuntimeException("El plan ya tiene un paquete de +" + req.deportistasExtra() + " deportistas");
        }
        jdbc.update("INSERT INTO paquetes_deportistas_saas (plan_id, nombre, deportistas_extra, precio_mensual, activo) "
                + "VALUES (?, ?, ?, ?, ?)", planId, nombre, req.deportistasExtra(), req.precioMensual(),
                !Boolean.FALSE.equals(req.activo()));
        historial.registrar("PAQUETE", planId, plan.get("nombre") + " · " + nombre, "creado", null,
                req.precioMensual(), null, "+" + req.deportistasExtra() + " deportistas");
        return planes();
    }

    @Transactional
    public List<PlanAdmin> actualizarPaquete(int paqueteId, PaqueteRequest req) {
        List<Map<String, Object>> filas = jdbc.queryForList(
                "SELECT id, plan_id, nombre, deportistas_extra, precio_mensual, activo FROM paquetes_deportistas_saas WHERE id = ?",
                paqueteId);
        if (filas.isEmpty()) {
            throw new RuntimeException("El paquete no existe");
        }
        Map<String, Object> p = filas.get(0);
        int planId = ((Number) p.get("plan_id")).intValue();
        int extra = ((Number) p.get("deportistas_extra")).intValue();
        if (req.deportistasExtra() != null && req.deportistasExtra() != extra) {
            throw new RuntimeException("El tamaño de un paquete no se cambia (afectaría el cupo de los clubes): "
                    + "crea uno nuevo y desactiva este");
        }
        String nombre = req.nombre() == null ? (String) p.get("nombre") : nombre(req.nombre());
        BigDecimal antes = (BigDecimal) p.get("precio_mensual");
        BigDecimal despues = req.precioMensual() == null ? antes : req.precioMensual();
        boolean cambiaPrecio = req.precioMensual() != null && cambio(antes, despues);
        boolean activoAntes = bool(p.get("activo"));
        boolean activo = req.activo() == null ? activoAntes : req.activo();
        String referencia = nombre;

        if (cambiaPrecio) {
            validarPrecio(despues, "El precio del paquete");
            List<Map<String, Object>> asign = jdbc.queryForList(
                    "SELECT cp.id, cp.club_id, cp.precio_acordado FROM clubes_paquetes_deportistas cp "
                            + "WHERE cp.paquete_id = ? AND (cp.fecha_fin IS NULL OR cp.fecha_fin >= CURRENT_DATE)",
                    paqueteId);
            Set<Integer> clubes = new HashSet<>();
            List<Integer> sinPactado = new ArrayList<>();
            List<Integer> conPactado = new ArrayList<>();
            for (Map<String, Object> a : asign) {
                int club = ((Number) a.get("club_id")).intValue();
                clubes.add(club);
                (a.get("precio_acordado") == null ? sinPactado : conPactado).add(club);
            }
            validarAlcance(req.alcance(), clubes);
            for (Integer club : aCongelar(req.alcance(), sinPactado)) {
                jdbc.update("UPDATE clubes_paquetes_deportistas SET precio_acordado = ? WHERE paquete_id = ? AND club_id = ? "
                        + "AND precio_acordado IS NULL AND (fecha_fin IS NULL OR fecha_fin >= CURRENT_DATE)", antes,
                        paqueteId, club);
                historial.registrar("CLUB", club, "Paquete " + nombre, "precio_acordado", null, antes,
                        req.alcance().tipo(), "Conserva el precio anterior del paquete");
            }
            for (Integer club : aLiberar(req.alcance(), conPactado)) {
                jdbc.update("UPDATE clubes_paquetes_deportistas SET precio_acordado = NULL WHERE paquete_id = ? AND club_id = ? "
                        + "AND (fecha_fin IS NULL OR fecha_fin >= CURRENT_DATE)", paqueteId, club);
                historial.registrar("CLUB", club, "Paquete " + nombre, "precio_acordado", "pactado", null,
                        req.alcance().tipo(), "Pasa al precio de lista del paquete");
            }
        }
        jdbc.update("UPDATE paquetes_deportistas_saas SET nombre = ?, precio_mensual = ?, activo = ? WHERE id = ?", nombre,
                despues, activo, paqueteId);
        if (cambiaPrecio) {
            historial.registrar("PAQUETE", paqueteId, referencia, "precio_mensual", antes, despues,
                    req.alcance().tipo(), null);
        }
        if (activo != activoAntes) {
            historial.registrar("PAQUETE", paqueteId, referencia, "activo", activoAntes, activo, null, null);
        }
        return planes();
    }

    // ------------------------------------------------------------------ funciones por plan

    public Matriz matriz() {
        List<PlanColumna> planes = jdbc.queryForList(
                "SELECT p.id, p.codigo, p.nombre, (SELECT COUNT(*) FROM clubes c WHERE c.plan_id = p.id AND c.id <> ?) n "
                        + "FROM planes_saas p ORDER BY p.orden, p.id", Club.PLATAFORMA_ID).stream()
                .map(f -> new PlanColumna(((Number) f.get("id")).intValue(), (String) f.get("codigo"),
                        (String) f.get("nombre"), ((Number) f.get("n")).intValue()))
                .toList();
        Map<String, Set<Integer>> traen = new LinkedHashMap<>();
        jdbc.queryForList("SELECT caracteristica, plan_id FROM planes_caracteristicas WHERE habilitada = 1")
                .forEach(f -> traen.computeIfAbsent((String) f.get("caracteristica"), k -> new HashSet<>())
                        .add(((Number) f.get("plan_id")).intValue()));
        List<FilaFuncion> filas = jdbc.queryForList(
                "SELECT codigo, nombre, descripcion, disponible FROM caracteristicas_saas ORDER BY orden").stream()
                .map(f -> new FilaFuncion((String) f.get("codigo"), (String) f.get("nombre"),
                        (String) f.get("descripcion"), bool(f.get("disponible")),
                        traen.getOrDefault((String) f.get("codigo"), Set.of())))
                .toList();
        return new Matriz(planes, filas);
    }

    @Transactional
    public CambioFuncion fijarFuncionDelPlan(int planId, String codigo, boolean habilitada) {
        Map<String, Object> plan = plan(planId);
        List<Map<String, Object>> c = jdbc.queryForList("SELECT nombre, disponible FROM caracteristicas_saas WHERE codigo = ?",
                codigo);
        if (c.isEmpty()) {
            throw new RuntimeException("La función no existe");
        }
        if (!bool(c.get(0).get("disponible"))) {
            throw new RuntimeException("La función «" + c.get(0).get("nombre") + "» aún no está construida");
        }
        boolean antes = !jdbc.queryForList("SELECT id FROM planes_caracteristicas WHERE plan_id = ? AND caracteristica = ? "
                + "AND habilitada = 1", Integer.class, planId, codigo).isEmpty();
        int afectados = 0;
        if (antes != habilitada) {
            jdbc.update("INSERT INTO planes_caracteristicas (plan_id, caracteristica, habilitada) VALUES (?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE habilitada = VALUES(habilitada)", planId, codigo, habilitada);
            afectados = habilitada ? funciones.alAgregarFuncionAlPlan(planId, codigo)
                    : funciones.alQuitarFuncionDelPlan(planId, codigo);
            historial.registrar("FUNCION", planId, plan.get("nombre") + " · " + c.get(0).get("nombre"), codigo,
                    antes ? "incluida" : "no incluida", habilitada ? "incluida" : "no incluida", null,
                    afectados + " club(es) del plan");
        }
        return new CambioFuncion(afectados, matriz());
    }

    // ------------------------------------------------------------------ excepciones por club

    public List<FilaExcepcion> excepciones(int clubId) {
        Integer planId = clubConPlan(clubId);
        Set<String> delPlan = new HashSet<>(jdbc.queryForList(
                "SELECT caracteristica FROM planes_caracteristicas WHERE plan_id = ? AND habilitada = 1", String.class,
                planId));
        Map<String, Map<String, Object>> propias = new LinkedHashMap<>();
        jdbc.queryForList("SELECT caracteristica, habilitada, motivo FROM clubes_caracteristicas WHERE club_id = ?", clubId)
                .forEach(f -> propias.put((String) f.get("caracteristica"), f));
        return jdbc.queryForList("SELECT codigo, nombre FROM caracteristicas_saas WHERE disponible = 1 ORDER BY orden")
                .stream().map(f -> {
                    String codigo = (String) f.get("codigo");
                    Map<String, Object> e = propias.get(codigo);
                    Boolean excepcion = e == null ? null : bool(e.get("habilitada"));
                    boolean enPlan = delPlan.contains(codigo);
                    return new FilaExcepcion(codigo, (String) f.get("nombre"), enPlan, excepcion,
                            e == null ? null : (String) e.get("motivo"), excepcion != null ? excepcion : enPlan);
                }).toList();
    }

    /** habilitada: true agrega la funcion al club, false se la quita, null borra la excepcion (vuelve a lo del plan). */
    @Transactional
    public List<FilaExcepcion> fijarExcepcion(int clubId, String codigo, Boolean habilitada, String motivo) {
        clubConPlan(clubId);
        List<Map<String, Object>> c = jdbc.queryForList("SELECT nombre, disponible FROM caracteristicas_saas WHERE codigo = ?",
                codigo);
        if (c.isEmpty() || !bool(c.get(0).get("disponible"))) {
            throw new RuntimeException("La función no existe o aún no está construida");
        }
        String m = motivo == null ? null : motivo.trim();
        if (habilitada != null && (m == null || m.isEmpty())) {
            throw new RuntimeException("Escribe el motivo de la excepción (cortesía, contrato, mora…)");
        }
        List<Map<String, Object>> antes = jdbc.queryForList(
                "SELECT habilitada FROM clubes_caracteristicas WHERE club_id = ? AND caracteristica = ?", clubId, codigo);
        String valorAntes = antes.isEmpty() ? "del plan" : bool(antes.get(0).get("habilitada")) ? "agrega" : "quita";
        if (habilitada == null) {
            jdbc.update("DELETE FROM clubes_caracteristicas WHERE club_id = ? AND caracteristica = ?", clubId, codigo);
        } else {
            jdbc.update("INSERT INTO clubes_caracteristicas (club_id, caracteristica, habilitada, motivo) VALUES (?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE habilitada = VALUES(habilitada), motivo = VALUES(motivo)", clubId, codigo,
                    habilitada, m.length() > 200 ? m.substring(0, 200) : m);
            if (habilitada) {
                jdbc.update("DELETE FROM clubes_caracteristicas_transicion WHERE club_id = ? AND caracteristica = ?", clubId,
                        codigo);
            }
        }
        String clubNombre = jdbc.queryForObject("SELECT nombre FROM clubes WHERE id = ?", String.class, clubId);
        historial.registrar("FUNCION", clubId, clubNombre + " · " + c.get(0).get("nombre"), codigo, valorAntes,
                habilitada == null ? "del plan" : habilitada ? "agrega" : "quita", null, m);
        funciones.olvidar(clubId);
        return excepciones(clubId);
    }

    // ------------------------------------------------------------------ utilidades

    private Map<String, Object> plan(int planId) {
        List<Map<String, Object>> r = jdbc.queryForList(
                "SELECT id, codigo, nombre, max_deportistas, precio_mensual, max_paquetes_deportistas, "
                        + "dias_solo_lectura_al_bajar, activo, orden FROM planes_saas WHERE id = ?", planId);
        if (r.isEmpty()) {
            throw new RuntimeException("El plan no existe");
        }
        return r.get(0);
    }

    private Integer clubConPlan(int clubId) {
        if (clubId == Club.PLATAFORMA_ID) {
            throw new RuntimeException("El club de la plataforma tiene todas las funciones");
        }
        List<Map<String, Object>> r = jdbc.queryForList("SELECT plan_id FROM clubes WHERE id = ?", clubId);
        if (r.isEmpty()) {
            throw new RuntimeException("Club no encontrado");
        }
        Object plan = r.get(0).get("plan_id");
        if (plan == null) {
            throw new RuntimeException("El club no tiene un plan asignado");
        }
        return ((Number) plan).intValue();
    }

    /** Bajar el cupo de un plan no debe dejar a ningun club (sin limite propio) por encima de su nuevo cupo. */
    private void validarQueCabenLosClubes(int planId, int nuevoLimite) {
        List<String> excedidos = new ArrayList<>();
        for (Map<String, Object> c : jdbc.queryForList(
                "SELECT id, nombre FROM clubes WHERE plan_id = ? AND id <> ? AND limite_deportistas IS NULL", planId,
                Club.PLATAFORMA_ID)) {
            int id = ((Number) c.get("id")).intValue();
            long activos = lookup.contarDeportistasActivos(id);
            if (activos > nuevoLimite + paquetes.cupoExtra(id, planId)) {
                excedidos.add(c.get("nombre") + " (" + activos + ")");
            }
        }
        if (!excedidos.isEmpty()) {
            throw new RuntimeException("No se puede bajar el cupo a " + nuevoLimite + ": estos clubes tienen más "
                    + "deportistas activos: " + String.join(", ", excedidos)
                    + ". Dales un límite propio o pídeles retirar deportistas.");
        }
    }

    private static void validarLimite(Integer max) {
        if (max != null && (max < 1 || max > 100000)) {
            throw new RuntimeException("El máximo de deportistas debe estar entre 1 y 100000");
        }
    }

    private static void validarEnteros(int maxPaquetes, int diasSoloLectura) {
        if (maxPaquetes < 0 || maxPaquetes > 50) {
            throw new RuntimeException("El máximo de paquetes por club debe estar entre 0 y 50");
        }
        if (diasSoloLectura < 0 || diasSoloLectura > 365) {
            throw new RuntimeException("Los días de solo lectura al bajar de plan deben estar entre 0 y 365");
        }
    }

    private static String nombre(String n) {
        String t = n == null ? "" : n.trim();
        if (t.isEmpty() || t.length() > 80) {
            throw new RuntimeException("El nombre es obligatorio y admite hasta 80 caracteres");
        }
        return t;
    }

    private int siguienteOrden() {
        Integer m = jdbc.queryForObject("SELECT COALESCE(MAX(orden), 0) FROM planes_saas", Integer.class);
        return (m == null ? 0 : m) + 1;
    }

    private static boolean bool(Object o) {
        return o instanceof Boolean b ? b : o instanceof Number n && n.intValue() != 0;
    }
}
