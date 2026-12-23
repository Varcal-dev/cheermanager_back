package com.varcal.cheermanager.integracion;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.DTO.Financiero.FacturaResponseDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoResponseDTO;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.Service.Auth.AuthService;
import com.varcal.cheermanager.Service.Auth.UsuarioService;
import com.varcal.cheermanager.Models.Auth.Permiso;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.repository.Auth.PermisoRepository;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.security.AutorizacionCache;
import com.varcal.cheermanager.Service.Persona.DeportistaConsultaService;
import com.varcal.cheermanager.Service.Persona.PersonaService;
import com.varcal.cheermanager.DTO.Persona.DeportistaBusquedaDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaOpcionDTO;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.DTO.Inventario.MovimientoInventarioDTO;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Inventario.CategoriaProducto;
import com.varcal.cheermanager.Models.Inventario.Producto;
import com.varcal.cheermanager.Models.Inventario.ProductoVariante;
import com.varcal.cheermanager.Service.Inventario.MovimientoInventarioService;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Inventario.CategoriaProductoRepository;
import com.varcal.cheermanager.repository.Inventario.ProductoRepository;
import com.varcal.cheermanager.repository.Inventario.ProductoVarianteRepository;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.DTO.Financiero.ResumenGeneracionCobrosDTO;
import com.varcal.cheermanager.Service.Financiero.PagoService;
import com.varcal.cheermanager.Service.Caja.CajaService;
import com.varcal.cheermanager.Service.Caja.ConciliacionService;
import com.varcal.cheermanager.Service.Dashboard.DashboardFinanzasService;
import com.varcal.cheermanager.Service.Reportes.AnalisisService;
import com.varcal.cheermanager.Service.Reportes.ReportesService;
import com.varcal.cheermanager.Service.Inventario.VentaService;
import com.varcal.cheermanager.DTO.Inventario.VentaDTO;
import com.varcal.cheermanager.Service.Org_dep.CobroMensualService;
import com.varcal.cheermanager.Service.Org_dep.InscripcionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
import com.varcal.cheermanager.repository.Financiero.TipoPagoRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.Service.Importacion.ExportesService;
import com.varcal.cheermanager.Service.Persona.CopiaDatosService;
import com.varcal.cheermanager.Tenant.TenantLookupRepository;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import com.varcal.cheermanager.Tenant.TenantContext;

/**
 * Pruebas contra MySQL 8 REAL (contenedor Docker), con el esquema creado por Flyway (V1+V2+V3) y
 * Hibernate en modo `validate`. Sin Docker se omiten (no fallan).
 *
 *  1) El contexto solo arranca si Flyway aplica todas las migraciones Y el esquema coincide con las
 *     entidades JPA (si falta una columna o un tipo no coincide, Hibernate aborta el arranque).
 *  2) Pagos simultaneos sobre la misma factura nunca superan el total (bloqueo pesimista).
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class MySqlRealIT {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("cheermanager").withUsername("cm").withPassword("cm");

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", MYSQL::getJdbcUrl);
        r.add("spring.datasource.username", MYSQL::getUsername);
        r.add("spring.datasource.password", MYSQL::getPassword);
        r.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        r.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");   // PERF-02: contar sentencias SQL
        r.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        r.add("spring.flyway.enabled", () -> "true");
        r.add("jwt.secret", () -> "dGVzdC1zZWNyZXRvLXBhcmEtcHJ1ZWJhcy1kZS1jaGVlcm1hbmFnZXItbWluaW1vLTMyLWJ5dGVzLW9rLW9r");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired javax.sql.DataSource dataSource;
    @Autowired PagoService pagoService;
    @Autowired ConciliacionService conciliacionService;
    @Autowired VentaService ventaService;
    @Autowired FacturaService facturaService;
    @Autowired PersonaService personaService;
    @Autowired DeportistaConsultaService consultaService;
    @Autowired UsuarioService usuarioService;
    @Autowired AuthService authService;
    @Autowired RolRepository rolRepository;
    @Autowired PermisoRepository permisoRepository;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @Autowired DeportistaRepository deportistaRepository;
    @Autowired com.varcal.cheermanager.Service.Gastos.GastoService gastoService;
    @Autowired com.varcal.cheermanager.Service.Gastos.TerceroService terceroService;
    @Autowired com.varcal.cheermanager.Service.Gastos.CategoriaGastoService categoriaGastoService;
    @Autowired com.varcal.cheermanager.Service.Tesoreria.TesoreriaService tesoreriaService;
    @Autowired com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository estadoPersonaRepository;
    @Autowired InscripcionService inscripcionService;
    @Autowired CobroMensualService cobroMensualService;
    @Autowired FacturaRepository facturaRepository;
    @Autowired PersonaRepository personaRepository;
    @Autowired TipoPagoRepository tipoPagoRepository;
    @Autowired MovimientoInventarioService movimientoInventarioService;
    @Autowired CategoriaProductoRepository categoriaProductoRepository;
    @Autowired ProductoRepository productoRepository;
    @Autowired ProductoVarianteRepository productoVarianteRepository;
    @Autowired UserRepository userRepository;
    @Autowired com.varcal.cheermanager.Service.Clubes.AdminPlanesService adminPlanes;
    @Autowired com.varcal.cheermanager.Service.Clubes.SuscripcionService suscripcionService;
    @Autowired MetodoPagoRepository metodoPagoRepository;
    @Autowired ExportesService exportesService;
    @Autowired CajaService cajaService;
    @Autowired ReportesService reportesService;
    @Autowired AnalisisService analisisService;
    @Autowired DashboardFinanzasService dashboardFinanzasService;
    @Autowired CopiaDatosService copiaDatosService;
    @Autowired TenantLookupRepository tenantLookup;

    @Test
    void flywayAplicaTodoYHibernateValidaElEsquema() throws Exception {
        // Si llegamos aqui el contexto arranco: migraciones OK y `validate` OK.
        // Versiones de migracion que tiene el proyecto: asi cada migracion nueva queda vigilada sin editar esta prueba.
        List<Integer> enElProyecto;
        try (java.util.stream.Stream<java.nio.file.Path> rutas = java.nio.file.Files.list(java.nio.file.Path.of("src/main/resources/db/migration"))) {
            enElProyecto = rutas.map(r -> java.util.regex.Pattern.compile("V(\\d+)__.+\\.sql").matcher(r.getFileName().toString()))
                    .filter(java.util.regex.Matcher::matches).map(m -> Integer.parseInt(m.group(1))).sorted().toList();
        }
        assertTrue(enElProyecto.size() > 50, "no se leyeron las migraciones del proyecto: " + enElProyecto.size());

        Integer ultima = jdbc.queryForObject(
                "SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success = 1", Integer.class);
        assertNotNull(ultima);
        assertEquals(enElProyecto.get(enElProyecto.size() - 1), ultima, "la ultima migracion del proyecto debe estar aplicada");
        Integer aplicadas = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND type = 'SQL'", Integer.class);
        assertEquals(enElProyecto.size(), aplicadas, "cada migracion del proyecto debe estar aplicada una sola vez");
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM clubes", Integer.class), "Plataforma + Ratels");
    }

    private String atributoDeColumna(String tabla, String columna, String atributo) {
        return jdbc.queryForObject("SELECT " + atributo + " FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = ? AND column_name = ?", String.class, tabla, columna);
    }

    @Test
    void lasMigracionesRecientesCreanLasColumnasEIndicesEsperados() {
        // V48: clave de idempotencia de los pagos. Nullable (los pagos antiguos y los de ventas no la llevan) y con un
        // indice UNIQUE (club_id, clave_idempotencia) como respaldo final de la logica de PagoService.
        assertEquals("YES", atributoDeColumna("pagos", "clave_idempotencia", "IS_NULLABLE"));
        assertEquals("varchar(64)", atributoDeColumna("pagos", "clave_idempotencia", "COLUMN_TYPE"));
        assertEquals(List.of("club_id", "clave_idempotencia"), jdbc.queryForList(
                "SELECT column_name FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'pagos' "
                        + "AND index_name = 'uk_pagos_clave_idempotencia' AND non_unique = 0 ORDER BY seq_in_index", String.class));

        // V50: cada club decide si aparece en "Unete": NOT NULL y por defecto NO aparece.
        assertEquals("NO", atributoDeColumna("clubes", "visible_en_unete", "IS_NULLABLE"));
        assertEquals("0", atributoDeColumna("clubes", "visible_en_unete", "COLUMN_DEFAULT"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM clubes WHERE visible_en_unete = 1", Integer.class),
                "ningun club debe aparecer en Unete sin haberlo aprobado");
    }

    @Test
    void v66CreaLosIndicesHistoricosConElClubAlFrente() {
        // V66: las tablas que mas crecen (auditoria, log_acceso, asistencias) filtran siempre por club_id, asi que
        // cada indice nuevo empieza por club_id. Se comprueban columnas y orden, no solo el nombre.
        assertIndice("auditoria", "idx_auditoria_club_fecha", List.of("club_id", "fecha"));
        assertIndice("auditoria", "idx_auditoria_club_tabla_fecha", List.of("club_id", "tabla_afectada", "fecha"));
        assertIndice("log_acceso", "idx_log_acceso_club_fecha", List.of("club_id", "fecha"));
        assertIndice("log_acceso", "idx_log_acceso_club_email_fecha", List.of("club_id", "email_intento", "fecha"));
        assertIndice("log_acceso", "idx_log_acceso_club_usuario_fecha", List.of("club_id", "usuario_id", "fecha"));
        assertIndice("asistencias", "idx_asistencias_club_fecha", List.of("club_id", "fecha"));
        assertIndice("asistencias", "idx_asistencias_club_deportista_fecha", List.of("club_id", "deportista_id", "fecha"));
    }

    @Test
    void v75PoneLaUnicidadEnLaBaseDeDatos() {
        assertUnico("evaluaciones", "uk_evaluacion_deportista_criterio_fecha",
                List.of("club_id", "deportista_id", "criterio_id", "fecha"));
        assertUnico("usuarios", "uk_usuarios_persona", List.of("persona_id"));
        assertUnico("grupo_entrenador", "uk_ge_activa",
                List.of("club_id", "grupo_entrenamiento_id", "entrenador_id", "activa_clave"));
        assertUnico("consentimientos", "uk_consent_vigente", List.of("club_id", "titular_id", "tipo", "vigente_clave"));
        assertUnico("wompi_transacciones", "uk_wompi_id", List.of("wompi_id"));
    }

    private void assertUnico(String tabla, String indice, List<String> columnas) {
        assertIndice(tabla, indice, columnas);
        assertEquals(0, jdbc.queryForObject("SELECT MIN(non_unique) FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?", Integer.class, tabla, indice),
                "el indice " + indice + " debe ser UNIQUE");
    }

    private void assertIndice(String tabla, String indice, List<String> columnas) {
        assertEquals(columnas, jdbc.queryForList(
                "SELECT column_name FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = ? "
                        + "AND index_name = ? ORDER BY seq_in_index", String.class, tabla, indice),
                "indice " + indice + " en " + tabla);
    }

    @Test
    void ochoSolicitudesSimultaneasConLaMismaClaveRegistranUnSoloPago() throws Exception {
        // F-1: la clave de idempotencia garantiza "exactamente una vez" aun cuando las solicitudes compiten. El bloqueo de
        // la factura las serializa y READ_COMMITTED hace que cada una vea el pago confirmado por la anterior.
        final int hilos = 8;
        final String clave = "it-idem-" + System.nanoTime();
        final Integer facturaId = TenantContext.runAs(2, () -> {
            Persona p = new Persona();
            p.setNombre("Prueba");
            p.setApellidos("Idempotencia");
            p = personaRepository.save(p);
            Factura f = new Factura();
            f.setNumeroFactura("IT-IDEM-" + System.nanoTime());
            f.setFechaEmision(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
            f.setPersona(p);
            f.setTotal(new BigDecimal("100000.00"));
            return facturaRepository.save(f).getId();
        });
        final Integer tipoPagoId = TenantContext.runAs(2, () -> tipoPagoRepository.findAll().get(0).getId());
        final Integer metodoPagoId = TenantContext.runAs(2, () -> metodoPagoRepository.findAll().get(0).getId());

        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<Integer>> resultados = new ArrayList<>();
        try {
            for (int i = 0; i < hilos; i++) {
                resultados.add(pool.submit((Callable<Integer>) () -> {
                    salida.await(); // todas arrancan a la vez
                    return TenantContext.runAs(2, () -> {
                        PagoDTO dto = new PagoDTO();
                        dto.setFacturaId(facturaId);
                        dto.setTipoPagoId(tipoPagoId);
                        dto.setMetodoPagoId(metodoPagoId);
                        dto.setFecha(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
                        dto.setEstado("Pagado");
                        dto.setMonto(new BigDecimal("10000.00"));
                        dto.setClaveIdempotencia(clave);
                        return pagoService.registrarPago(dto).getId();
                    });
                }));
            }
            salida.countDown();
            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (Future<Integer> f : resultados) {
                ids.add(f.get(60, TimeUnit.SECONDS)); // ninguna debe fallar: las repetidas devuelven el pago original
            }
            assertEquals(1, ids.size(), "todas las solicitudes deben devolver el mismo pago");
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM pagos WHERE clave_idempotencia = ?", Integer.class, clave),
                "debe existir un solo pago con esa clave");
        BigDecimal saldo = TenantContext.runAs(2, () -> pagoService.calcularSaldoPendiente(facturaId));
        assertEquals(0, new BigDecimal("90000.00").compareTo(saldo), "el saldo se descuenta una sola vez, quedo: " + saldo);
    }

    @Test
    void pagosSimultaneosNoSuperanElTotalDeLaFactura() throws Exception {
        final int hilos = 8;
        final BigDecimal total = new BigDecimal("100000.00");
        final BigDecimal monto = new BigDecimal("30000.00"); // caben exactamente 3 pagos (90.000)

        final Integer facturaId = TenantContext.runAs(2, () -> {
            Persona p = new Persona();
            p.setNombre("Prueba");
            p.setApellidos("Concurrencia");
            p = personaRepository.save(p);
            Factura f = new Factura();
            f.setNumeroFactura("IT-" + System.nanoTime());
            f.setFechaEmision(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
            f.setPersona(p);
            f.setTotal(total);
            return facturaRepository.save(f).getId();
        });
        final Integer tipoPagoId = TenantContext.runAs(2, () -> tipoPagoRepository.findAll().get(0).getId());
        final Integer metodoPagoId = TenantContext.runAs(2, () -> metodoPagoRepository.findAll().get(0).getId());

        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<Boolean>> resultados = new ArrayList<>();
        for (int i = 0; i < hilos; i++) {
            Callable<Boolean> tarea = () -> {
                salida.await(); // todos arrancan a la vez
                try {
                    TenantContext.runAs(2, () -> {
                        PagoDTO dto = new PagoDTO();
                        dto.setFacturaId(facturaId);
                        dto.setTipoPagoId(tipoPagoId);
                        dto.setMetodoPagoId(metodoPagoId);
                        dto.setFecha(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
                        dto.setEstado("Pagado");
                        dto.setMonto(monto);
                        pagoService.registrarPago(dto);
                    });
                    return true;
                } catch (RuntimeException e) {
                    return false; // rechazado por exceder el saldo
                }
            };
            resultados.add(pool.submit(tarea));
        }
        salida.countDown();
        int aceptados = 0;
        for (Future<Boolean> f : resultados) {
            if (f.get()) aceptados++;
        }
        pool.shutdown();

        BigDecimal pagado = jdbc.queryForObject(
                "SELECT COALESCE(SUM(monto),0) FROM pagos WHERE factura_id = ? AND estado = 'Pagado'",
                BigDecimal.class, facturaId);
        assertTrue(pagado.compareTo(total) <= 0, "se pago mas que el total de la factura: " + pagado);
        assertEquals(3, aceptados, "con 8 intentos de 30.000 sobre 100.000 deben caber exactamente 3");
    }

    // ---------------------------------------------------------------------------------------------------------
    // F0-1: confirmar y anular pagos de una misma factura van en serie y ven lo que dejo la operacion anterior.
    // La prueba retiene el bloqueo de la factura desde otra conexion para que las dos operaciones queden esperando
    // a la vez; al soltarlo se ejecutan una detras de otra. Asi la carrera se provoca siempre, no por azar.
    // ---------------------------------------------------------------------------------------------------------

    private Integer crearFacturaConcurrenciaClub2(String total) {
        return TenantContext.runAs(2, () -> {
            Persona p = new Persona();
            p.setNombre("Prueba");
            p.setApellidos("F01 " + System.nanoTime());
            p = personaRepository.save(p);
            return crearFactura(p, "ITF-" + System.nanoTime(), total, false);
        });
    }

    private Integer registrarPendienteClub2(Integer facturaId, String monto) {
        return TenantContext.runAs(2, () -> {
            PagoDTO dto = new PagoDTO();
            dto.setFacturaId(facturaId);
            dto.setTipoPagoId(tipoPagoRepository.findAll().get(0).getId());
            dto.setMetodoPagoId(metodoPagoRepository.findAll().get(0).getId());
            dto.setFecha(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
            dto.setEstado("Pendiente");
            dto.setMonto(new BigDecimal(monto));
            return pagoService.registrarPago(dto).getId();
        });
    }

    /** Lanza las operaciones con la factura bloqueada, suelta el bloqueo y devuelve cuales terminaron bien. */
    private List<Boolean> ejecutarConLaFacturaBloqueada(Integer facturaId, List<Runnable> operaciones) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(operaciones.size());
        List<Future<Boolean>> resultados = new ArrayList<>();
        try {
            try (Connection bloqueo = dataSource.getConnection()) {
                bloqueo.setAutoCommit(false);
                try (PreparedStatement ps = bloqueo.prepareStatement("SELECT id FROM facturas WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, facturaId);
                    ps.executeQuery();
                    for (Runnable operacion : operaciones) {
                        resultados.add(pool.submit((Callable<Boolean>) () -> {
                            try {
                                TenantContext.runAs(2, operacion);
                                return true;
                            } catch (RuntimeException e) {
                                System.out.println("F0-1: operacion rechazada: " + e.getMessage());
                                return false;
                            }
                        }));
                        Thread.sleep(1000); // entra y queda esperando el bloqueo antes de lanzar la siguiente
                    }
                    for (Future<Boolean> f : resultados) {
                        assertFalse(f.isDone(), "la operacion debia estar esperando el bloqueo de la factura");
                    }
                } finally {
                    bloqueo.rollback();
                    bloqueo.setAutoCommit(true);
                }
            }
            List<Boolean> salida = new ArrayList<>();
            for (Future<Boolean> f : resultados) {
                salida.add(f.get(60, TimeUnit.SECONDS));
            }
            return salida;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void dosConfirmacionesSimultaneasNoSuperanElTotalDeLaFactura() throws Exception {
        Integer facturaId = crearFacturaConcurrenciaClub2("100000.00");
        Integer pago1 = registrarPendienteClub2(facturaId, "80000.00");
        Integer pago2 = registrarPendienteClub2(facturaId, "80000.00");

        List<Boolean> resultados = ejecutarConLaFacturaBloqueada(facturaId, List.of(
                () -> pagoService.actualizarEstado(pago1, "Pagado"),
                () -> pagoService.actualizarEstado(pago2, "Pagado")));

        BigDecimal pagado = jdbc.queryForObject(
                "SELECT COALESCE(SUM(monto),0) FROM pagos WHERE factura_id = ? AND estado = 'Pagado'",
                BigDecimal.class, facturaId);
        assertEquals(0, new BigDecimal("80000.00").compareTo(pagado), "solo cabe uno de los dos pagos: " + pagado);
        assertEquals(1, resultados.stream().filter(Boolean::booleanValue).count(),
                "una confirmacion pasa y la otra se rechaza");
    }


    /** Bloquea la obligacion (como lo haria otro pago en curso), lanza las operaciones y devuelve cuales terminaron bien. */
    private List<Boolean> ejecutarConLaObligacionBloqueada(Integer obligacionId, List<Runnable> operaciones) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(operaciones.size());
        List<Future<Boolean>> resultados = new ArrayList<>();
        try {
            try (Connection bloqueo = dataSource.getConnection()) {
                bloqueo.setAutoCommit(false);
                try (PreparedStatement ps = bloqueo.prepareStatement("SELECT id FROM obligaciones WHERE id = ? FOR UPDATE")) {
                    ps.setInt(1, obligacionId);
                    ps.executeQuery();
                    for (Runnable operacion : operaciones) {
                        resultados.add(pool.submit((Callable<Boolean>) () -> {
                            try {
                                TenantContext.runAs(2, operacion);
                                return true;
                            } catch (RuntimeException e) {
                                System.out.println("F1: operacion rechazada: " + e.getMessage());
                                return false;
                            }
                        }));
                        Thread.sleep(1000);
                    }
                    for (Future<Boolean> f : resultados) {
                        assertFalse(f.isDone(), "la operacion debia estar esperando el bloqueo de la obligacion");
                    }
                } finally {
                    bloqueo.rollback();
                    bloqueo.setAutoCommit(true);
                }
            }
            List<Boolean> salida = new ArrayList<>();
            for (Future<Boolean> f : resultados) {
                salida.add(f.get(60, TimeUnit.SECONDS));
            }
            return salida;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void dosPagosSimultaneosAUnGastoNoSuperanSuSaldo() throws Exception {
        final String marcador = Long.toString(System.nanoTime(), 36);
        final Integer[] ids = new Integer[3]; // tercero, cuenta, obligacion
        final Integer categoriaId = TenantContext.runAs(2, () -> {
            var t = terceroService.crear(new com.varcal.cheermanager.Service.Gastos.TerceroService.TerceroRequest(
                    "PROVEEDOR", "NATURAL", "CC", "9" + Math.abs(marcador.hashCode()), null, "ItProv " + marcador, false,
                    null, null, null, null, null));
            ids[0] = t.getId();
            ids[1] = tesoreriaService.crearCuenta(new com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.CuentaRequest(
                    "ItCaja " + marcador, "EFECTIVO", new BigDecimal("1000000"), null)).id();
            var c = categoriaGastoService.crear(new com.varcal.cheermanager.Service.Gastos.CategoriaGastoService.CategoriaRequest(
                    "ItCat " + marcador, null, null, null));
            return c.getId();
        });
        // La app valida contra la fecha de Bogota; el runner del CI esta en UTC y de noche iria un dia adelantado.
        final LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Bogota"));
        TenantContext.runAs(2, () -> { ids[2] = gastoService.crear(new com.varcal.cheermanager.Service.Gastos.GastoService.ObligacionRequest(
                ids[0], categoriaId, "Gasto concurrencia " + marcador, hoy, hoy.plusDays(30), new BigDecimal("100000"),
                BigDecimal.ZERO, BigDecimal.ZERO, "RECIBO", "R-" + marcador, null, null)).obligacion().id(); });

        List<Boolean> resultados = ejecutarConLaObligacionBloqueada(ids[2], List.of(
                () -> gastoService.pagar(new com.varcal.cheermanager.Service.Gastos.GastoService.PagoRequest(
                        ids[0], ids[1], hoy, new BigDecimal("80000"), "P1-" + marcador,
                        List.of(new com.varcal.cheermanager.Service.Gastos.GastoService.AplicacionRequest(ids[2], new BigDecimal("80000"))))),
                () -> gastoService.pagar(new com.varcal.cheermanager.Service.Gastos.GastoService.PagoRequest(
                        ids[0], ids[1], hoy, new BigDecimal("80000"), "P2-" + marcador,
                        List.of(new com.varcal.cheermanager.Service.Gastos.GastoService.AplicacionRequest(ids[2], new BigDecimal("80000")))))));

        BigDecimal aplicado = jdbc.queryForObject(
                "SELECT COALESCE(SUM(monto),0) FROM pagos_aplicaciones WHERE obligacion_id = ? AND anulada = 0",
                BigDecimal.class, ids[2]);
        assertEquals(0, new BigDecimal("80000").compareTo(aplicado), "solo cabe uno de los dos pagos: " + aplicado);
        assertEquals(1, resultados.stream().filter(Boolean::booleanValue).count(), "un pago pasa y el otro se rechaza");
    }

    @Test
    void confirmarMientrasSeAnulaNoRevivePago() throws Exception {
        Integer facturaId = crearFacturaConcurrenciaClub2("100000.00");
        Integer pagoId = registrarPendienteClub2(facturaId, "80000.00");

        List<Boolean> resultados = ejecutarConLaFacturaBloqueada(facturaId, List.of(
                () -> pagoService.anular(pagoId, "Anulado durante la prueba"),
                () -> pagoService.actualizarEstado(pagoId, "Pagado")));

        Map<String, Object> pago = jdbc.queryForMap("SELECT estado, motivo_anulacion FROM pagos WHERE id = ?", pagoId);
        assertTrue(resultados.get(0), "la anulacion debe completarse");
        assertEquals("Anulado", pago.get("estado"));
        assertEquals("Anulado durante la prueba", pago.get("motivo_anulacion"));
    }

    // ---------------------------------------------------------------------------------------------------------
    // F0-2: conciliar y anular van en serie. Un pago anulado no revive y uno conciliado no se anula.
    // ---------------------------------------------------------------------------------------------------------

    private Integer metodoTransferenciaClub2() {
        return TenantContext.runAs(2, () -> metodoPagoRepository.findAll().stream()
                .filter(m -> m.getMetodo().startsWith("Transferencia")).findFirst().orElseThrow().getId());
    }

    private Integer registrarTransferenciaClub2(Integer facturaId, String monto) {
        Integer metodoId = metodoTransferenciaClub2();
        Integer tipoId = TenantContext.runAs(2, () -> tipoPagoRepository.findAll().get(0).getId());
        pagarEnClub2(facturaId, monto, tipoId, metodoId);
        return jdbc.queryForObject("SELECT MAX(id) FROM pagos WHERE factura_id = ?", Integer.class, facturaId);
    }

    private void pagarEnClub2(Integer facturaId, String monto, Integer tipoId, Integer metodoId) {
        TenantContext.runAs(2, () -> pagar(facturaId, monto, tipoId, metodoId));
    }

    @Test
    void conciliarMientrasSeAnulaNoRevivePago() throws Exception {
        Integer facturaId = crearFacturaConcurrenciaClub2("100000.00");
        Integer pagoId = registrarTransferenciaClub2(facturaId, "80000.00");

        List<Boolean> resultados = ejecutarConLaFacturaBloqueada(facturaId, List.of(
                () -> pagoService.anular(pagoId, "Anulado durante la prueba"),
                () -> conciliacionService.marcar(List.of(pagoId), true)));

        Map<String, Object> pago = jdbc.queryForMap(
                "SELECT estado, motivo_anulacion, conciliado_en FROM pagos WHERE id = ?", pagoId);
        assertTrue(resultados.get(0), "la anulacion debe completarse");
        assertFalse(resultados.get(1), "no se concilia un pago anulado");
        assertEquals("Anulado", pago.get("estado"));
        assertEquals("Anulado durante la prueba", pago.get("motivo_anulacion"));
        assertNull(pago.get("conciliado_en"));
    }

    @Test
    void anularMientrasSeConciliaSeRechaza() throws Exception {
        Integer facturaId = crearFacturaConcurrenciaClub2("100000.00");
        Integer pagoId = registrarTransferenciaClub2(facturaId, "80000.00");

        List<Boolean> resultados = ejecutarConLaFacturaBloqueada(facturaId, List.of(
                () -> conciliacionService.marcar(List.of(pagoId), true),
                () -> pagoService.anular(pagoId, "Anulado durante la prueba")));

        Map<String, Object> pago = jdbc.queryForMap("SELECT estado, conciliado_en FROM pagos WHERE id = ?", pagoId);
        assertTrue(resultados.get(0), "la conciliacion debe completarse");
        assertFalse(resultados.get(1), "no se anula un pago conciliado");
        assertEquals("Pagado", pago.get("estado"));
        assertNotNull(pago.get("conciliado_en"));
    }

    @Test
    void anularUnaVentaMientrasSeConciliaSuPagoSeRechazaCompleta() throws Exception {
        Long usuarioId = crearUsuarioClub2();
        Integer varianteId = crearVarianteConStock(5);
        Integer ventaId = comoUsuario(usuarioId, () -> TenantContext.runAs(2, () -> {
            Persona p = new Persona();
            p.setNombre("Prueba");
            p.setApellidos("F02 " + System.nanoTime());
            p = personaRepository.save(p);
            VentaDTO.ItemVentaDTO item = new VentaDTO.ItemVentaDTO();
            item.setProductoVarianteId(varianteId);
            item.setCantidad(2);
            VentaDTO dto = new VentaDTO();
            dto.setPersonaId(p.getId());
            dto.setMetodoPago("Transferencia");
            dto.setItems(List.of(item));
            return ventaService.registrar(dto).getId();
        }));
        Integer facturaId = jdbc.queryForObject("SELECT factura_id FROM ventas WHERE id = ?", Integer.class, ventaId);
        Integer pagoId = jdbc.queryForObject("SELECT id FROM pagos WHERE factura_id = ?", Integer.class, facturaId);

        List<Boolean> resultados = ejecutarConLaFacturaBloqueada(facturaId, List.of(
                () -> conciliacionService.marcar(List.of(pagoId), true),
                () -> comoUsuario(usuarioId, () -> ventaService.anular(ventaId, "Anulada durante la prueba"))));

        assertTrue(resultados.get(0), "la conciliacion debe completarse");
        assertFalse(resultados.get(1), "no se anula una venta con un pago conciliado");
        assertEquals("Pagado",
                jdbc.queryForObject("SELECT estado FROM pagos WHERE id = ?", String.class, pagoId));
        assertEquals(3, jdbc.queryForObject("SELECT stock_actual FROM producto_variantes WHERE id = ?",
                Integer.class, varianteId), "el stock no se devuelve");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ventas WHERE id = ? AND anulada = TRUE",
                Integer.class, ventaId));
    }

    // ---------------------------------------------------------------------------------------------------------
    // F0-3: las ventas a externos entran en caja, reportes y tablero; los cierres anteriores no cambian.
    // ---------------------------------------------------------------------------------------------------------

    private Integer sembrarVentaExterna(int clubId, LocalDate fecha, String comprador, String metodo, String total,
            boolean anulada) {
        return insertar("INSERT INTO ventas (club_id, fecha, total, metodo_pago, nombre_comprador_externo, anulada) "
                + "VALUES (?, ?, ?, ?, ?, ?)", clubId, java.sql.Date.valueOf(fecha), new BigDecimal(total), metodo,
                comprador, anulada);
    }

    private static void assertDinero(String esperado, BigDecimal real) {
        assertTrue(real != null && new BigDecimal(esperado).compareTo(real) == 0, "esperaba " + esperado + " y fue " + real);
    }

    @Test
    void lasVentasAExternosEntranEnCajaReportesYTablero() {
        LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        LocalDate dia = hoy.minusDays(200); // fecha propia de esta prueba: ninguna otra siembra nada ahi
        String comprador = "ItF03" + Long.toString(System.nanoTime(), 36);

        Integer ventaId = sembrarVentaExterna(2, dia, comprador, "Efectivo", "1000.00", false);
        sembrarVentaExterna(2, dia, comprador, "efectivo", "500.00", false);
        sembrarVentaExterna(2, dia, comprador, "Transferencia", "2000.00", false);
        sembrarVentaExterna(2, dia, comprador, "Efectivo", "700.00", true);
        sembrarVentaExterna(1, dia, "ItOtroClub", "Efectivo", "999.00", false);
        // Cierre hecho antes de V49: la columna nueva queda en 0.
        insertar("INSERT INTO cierres_caja (club_id, fecha, estado, total_pagado, efectivo_esperado) "
                + "VALUES (2, ?, 'CERRADA', 0, 0)", java.sql.Date.valueOf(dia));

        CajaService.Resumen antiguo = TenantContext.runAs(2, () -> cajaService.resumen(dia));
        assertDinero("0", antiguo.totalPagado());
        assertDinero("3500", antiguo.externasFueraDelCierre());
        assertDinero("1500", antiguo.efectivoFueraDelCierre());
        assertFalse(antiguo.desfaseConCierre());

        // Con la caja cerrada no se puede anular la venta, y no cambia nada.
        assertThrows(RuntimeException.class,
                () -> TenantContext.runAs(2, () -> ventaService.anular(ventaId, "Anulada durante la prueba")));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ventas WHERE id = ? AND anulada = TRUE",
                Integer.class, ventaId));

        CajaService.Resumen abierto = TenantContext.runAs(2, () -> cajaService.reabrir(dia, "Reabierta por la prueba"));
        assertDinero("3500", abierto.totalPagado());
        assertDinero("1500", abierto.efectivoEsperado());
        assertEquals(List.of("Efectivo", "Transferencia bancaria"),
                abierto.porMetodo().stream().map(CajaService.Linea::nombre).toList());
        assertEquals(3, abierto.porTipo().get(0).cantidad());
        assertEquals(1, abierto.anulados());
        assertDinero("700", abierto.totalAnulado());

        CajaService.Resumen cerrado = TenantContext.runAs(2,
                () -> cajaService.cerrar(dia, new BigDecimal("1500"), null));
        assertFalse(cerrado.desfaseConCierre());
        assertDinero("0", cerrado.externasFueraDelCierre());
        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT incluye_ventas_externas AS incluye, total_pagado FROM cierres_caja WHERE club_id = 2 AND fecha = ?",
                java.sql.Date.valueOf(dia));
        assertEquals(Boolean.TRUE, fila.get("incluye"));
        assertDinero("3500", (BigDecimal) fila.get("total_pagado"));

        ReportesService.Financiero rep = TenantContext.runAs(2, () -> reportesService.financiero(dia, dia, hoy));
        assertDinero("3500", rep.totales().cobrado());
        assertDinero("3500", rep.totales().ventasExternas());
        assertEquals(3, rep.totales().numeroVentasExternas());
        assertEquals(0, rep.totales().pagos());
        assertDinero("3500", rep.meses().get(0).cobrado());
        assertEquals(List.of("Transferencia bancaria", "Efectivo"),
                rep.porMetodo().stream().map(ReportesService.Item::nombre).toList());
        assertDinero("3500",
                TenantContext.runAs(2, () -> analisisService.analizar(dia, dia, hoy)).resumen().cobrado());

        String csv = TenantContext.runAs(2,
                () -> new String(exportesService.ventas(dia, dia), StandardCharsets.UTF_8));
        assertTrue(csv.contains(comprador), csv);
        assertTrue(csv.contains("Transferencia bancaria"), csv);
        assertFalse(csv.contains("ItOtroClub"), csv);

        BigDecimal antes = TenantContext.runAs(2, () -> dashboardFinanzasService.obtenerResumen()).getRecaudoMesActual();
        Integer deHoy = sembrarVentaExterna(2, hoy, comprador, "Efectivo", "1234.00", false);
        BigDecimal despues = TenantContext.runAs(2, () -> dashboardFinanzasService.obtenerResumen()).getRecaudoMesActual();
        assertDinero("1234", despues.subtract(antes));
        jdbc.update("DELETE FROM ventas WHERE id = ?", deHoy);
    }

    /** Ejecuta con el usuario autenticado (los movimientos de inventario lo exigen) en el hilo actual. */
    private <T> T comoUsuario(Long usuarioId, java.util.function.Supplier<T> accion) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("it", null, List.of());
        auth.setDetails(Map.of("userId", usuarioId));
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            return accion.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // INV-01: el stock no se pierde ni se sobrevende cuando varias operaciones coinciden sobre la misma variante.
    // ---------------------------------------------------------------------------------------------------------

    private Long crearUsuarioClub2() {
        return TenantContext.runAs(2, () -> {
            Usuario u = new Usuario();
            String sufijo = Long.toString(System.nanoTime(), 36);
            u.setUsername("it-inv-" + sufijo);
            u.setEmail("it-inv-" + sufijo + "@example.com");
            u.setPasswordHash("no-se-usa");
            return Long.valueOf(userRepository.save(u).getId());
        });
    }

    private Integer crearVarianteConStock(int stock) {
        return TenantContext.runAs(2, () -> {
            String sufijo = Long.toString(System.nanoTime(), 36);
            CategoriaProducto c = new CategoriaProducto();
            c.setNombre("IT-cat-" + sufijo);
            c.setCodigo(sufijo.substring(sufijo.length() - 3).toUpperCase());
            c = categoriaProductoRepository.save(c);
            Producto p = new Producto();
            p.setSku("IT-" + sufijo);
            p.setNombre("Producto IT " + sufijo);
            p.setCategoriaProducto(c);
            p.setRequiereControlStock(true);
            p = productoRepository.save(p);
            ProductoVariante v = new ProductoVariante();
            v.setProducto(p);
            v.setSkuVariante("ITV-" + sufijo);
            v.setPrecioVenta(new BigDecimal("1000.00"));
            v.setStockActual(stock);
            return productoVarianteRepository.save(v).getId();
        });
    }

    /** Ejecuta cada tipo/cantidad en su propio hilo, todos a la vez. Devuelve cuantos fueron aceptados. */
    private int ejecutarMovimientosSimultaneos(Integer varianteId, Long usuarioId, List<String> tipos) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tipos.size());
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<Boolean>> resultados = new ArrayList<>();
        for (String tipo : tipos) {
            resultados.add(pool.submit((Callable<Boolean>) () -> {
                salida.await();
                try {
                    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("it", null, List.of());
                    auth.setDetails(Map.of("userId", usuarioId));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                    TenantContext.runAs(2, () -> {
                        MovimientoInventarioDTO dto = new MovimientoInventarioDTO();
                        dto.setProductoVarianteId(varianteId);
                        dto.setTipo(tipo);
                        dto.setCantidad(1);
                        dto.setMotivo("IT concurrencia");
                        movimientoInventarioService.registrar(dto);
                    });
                    return true;
                } catch (RuntimeException e) {
                    return false; // p. ej. "Stock insuficiente"
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }
        salida.countDown();
        int aceptados = 0;
        for (Future<Boolean> f : resultados) {
            if (f.get()) aceptados++;
        }
        pool.shutdown();
        return aceptados;
    }

    @Test
    void ventasSimultaneasNoSobrevendenElStock() throws Exception {
        Long usuarioId = crearUsuarioClub2();
        Integer varianteId = crearVarianteConStock(3);

        int aceptados = ejecutarMovimientosSimultaneos(varianteId, usuarioId, java.util.Collections.nCopies(8, "salida"));

        Integer stock = jdbc.queryForObject("SELECT stock_actual FROM producto_variantes WHERE id = ?", Integer.class, varianteId);
        Integer salidas = jdbc.queryForObject(
                "SELECT COUNT(*) FROM movimientos_inventario WHERE producto_variante_id = ? AND tipo = 'salida'",
                Integer.class, varianteId);
        assertEquals(3, aceptados, "con stock 3 y 8 salidas de 1 unidad solo 3 deben aceptarse");
        assertEquals(0, stock, "el stock final debe ser 0 (nunca negativo)");
        assertEquals(3, salidas, "cada unidad vendida debe quedar registrada una vez");
    }

    @Test
    void entradasYSalidasSimultaneasConservanElStock() throws Exception {
        Long usuarioId = crearUsuarioClub2();
        Integer varianteId = crearVarianteConStock(100);

        List<String> tipos = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tipos.add("entrada");
            tipos.add("salida");
        }
        int aceptados = ejecutarMovimientosSimultaneos(varianteId, usuarioId, tipos);

        Integer stock = jdbc.queryForObject("SELECT stock_actual FROM producto_variantes WHERE id = ?", Integer.class, varianteId);
        Integer movimientos = jdbc.queryForObject(
                "SELECT COUNT(*) FROM movimientos_inventario WHERE producto_variante_id = ?", Integer.class, varianteId);
        assertEquals(20, aceptados, "con stock de sobra todas las operaciones deben aceptarse");
        assertEquals(100, stock, "10 entradas y 10 salidas de 1 unidad deben dejar el stock en 100");
        assertEquals(20, movimientos);
    }

    // ===== FIN-01: una mensualidad por inscripcion y periodo =====

    private Integer insertar(String sql, Object... args) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, kh);
        return kh.getKey().intValue();
    }

    /** Persona + deportista + plan + inscripcion ACTIVA con plan de mensualidad, en el club 2 (Ratels). */
    private Integer crearInscripcionConMensualidadClub2() {
        Integer personaId = insertar("INSERT INTO personas (nombre, apellidos, club_id) VALUES (?, ?, 2)",
                "Prueba", "Mensualidad " + System.nanoTime());
        Integer estadoId = jdbc.queryForObject("SELECT id FROM estados_persona LIMIT 1", Integer.class);
        Integer deportistaId = insertar("INSERT INTO deportistas (persona_id, estado_id, club_id) VALUES (?, ?, 2)",
                personaId, estadoId);
        List<Integer> tipos = jdbc.queryForList("SELECT id FROM tipos_planes_pago WHERE club_id = 2 LIMIT 1", Integer.class);
        Integer tipoId = tipos.isEmpty()
                ? insertar("INSERT INTO tipos_planes_pago (categoria, duracion_meses, nombre, club_id) VALUES ('MENSUAL', 1, 'IT FIN-01', 2)")
                : tipos.get(0);
        Integer planId = insertar("INSERT INTO planes_pago (nombre, valor_mensual, fecha_vigencia_inicio, tipo_plan_id, club_id) "
                + "VALUES (?, 80000.00, '2026-01-01', ?, 2)", "Plan IT FIN-01 " + System.nanoTime(), tipoId);
        return insertar("INSERT INTO inscripciones (deportista_id, plan_pago_id, plan_mensualidad_id, fecha_inscripcion, estado, club_id) "
                + "VALUES (?, ?, ?, '2026-01-15', 'Activa', 2)", deportistaId, planId, planId);
    }

    @Test
    void eliminarUnaInscripcionEsperaElBloqueoDeSuFactura() throws Exception {
        final Integer inscripcionId = crearInscripcionConMensualidadClub2();
        final Integer personaId = jdbc.queryForObject(
                "SELECT d.persona_id FROM inscripciones i JOIN deportistas d ON d.id = i.deportista_id WHERE i.id = ?",
                Integer.class, inscripcionId);
        final Integer facturaId = insertar("INSERT INTO facturas (numero_factura, fecha_emision, persona_id, total, anulada, inscripcion_id, club_id) "
                + "VALUES (?, '2026-12-01', ?, 80000.00, 0, ?, 2)", "ITE-" + System.nanoTime(), personaId, inscripcionId);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection bloqueo = dataSource.getConnection()) {
            bloqueo.setAutoCommit(false);
            Future<Boolean> eliminar;
            try (PreparedStatement ps = bloqueo.prepareStatement("SELECT id FROM facturas WHERE id = ? FOR UPDATE")) {
                ps.setInt(1, facturaId);
                ps.executeQuery();
                eliminar = pool.submit((Callable<Boolean>) () -> {
                    TenantContext.runAs(2, () -> inscripcionService.eliminarInscripcion(inscripcionId));
                    return true;
                });
                Thread.sleep(1500);
                assertFalse(eliminar.isDone(), "eliminar la inscripcion debia esperar el bloqueo de su factura");
            } finally {
                bloqueo.rollback();
                bloqueo.setAutoCommit(true);
            }
            assertTrue(eliminar.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT anulada FROM facturas WHERE id = ?", Integer.class, facturaId),
                "sin pagos, la factura queda anulada");
    }

    @Test
    void dosGeneracionesSimultaneasDelMismoPeriodoDejanUnaSolaMensualidad() throws Exception {
        final Integer inscripcionId = crearInscripcionConMensualidadClub2();
        final String periodo = "2026-09";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch salida = new CountDownLatch(1);
        List<Future<ResumenGeneracionCobrosDTO>> resultados = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            resultados.add(pool.submit(() -> {
                salida.await(); // el job y el boton manual arrancan a la vez
                return TenantContext.runAs(2, () -> cobroMensualService.generarCobrosMensualidad(periodo));
            }));
        }
        salida.countDown();
        int generadas = 0;
        int yaFacturadas = 0;
        for (Future<ResumenGeneracionCobrosDTO> f : resultados) {
            ResumenGeneracionCobrosDTO r = f.get();
            assertTrue(r.getErrores().isEmpty(), "una colision no debe reportarse como error: " + r.getErrores());
            generadas += r.getFacturasGeneradas();
            yaFacturadas += r.getYaFacturadas();
        }
        pool.shutdown();

        Integer facturas = jdbc.queryForObject(
                "SELECT COUNT(*) FROM facturas WHERE inscripcion_id = ? AND periodo = ?", Integer.class, inscripcionId, periodo);
        assertEquals(1, facturas, "debe existir exactamente UNA mensualidad del periodo");
        assertEquals(1, generadas, "solo un proceso la crea");
        assertEquals(1, yaFacturadas, "el otro la cuenta como ya facturada");
    }

    @Test
    void elIndiceUnicoRechazaElPeriodoRepetidoPeroNoLasFacturasSinPeriodo() {
        Integer inscripcionId = crearInscripcionConMensualidadClub2();
        Integer personaId = jdbc.queryForObject("SELECT p.id FROM personas p JOIN deportistas d ON d.persona_id = p.id "
                + "JOIN inscripciones i ON i.deportista_id = d.id WHERE i.id = ?", Integer.class, inscripcionId);
        String sql = "INSERT INTO facturas (numero_factura, fecha_emision, persona_id, total, inscripcion_id, periodo, club_id) "
                + "VALUES (?, '2026-10-01', ?, 80000.00, ?, ?, 2)";

        // Sin periodo (inscripcion, tienda, manuales): MySQL admite varios NULL en un UNIQUE.
        insertar(sql, "IT-NULL-A-" + System.nanoTime(), personaId, inscripcionId, null);
        insertar(sql, "IT-NULL-B-" + System.nanoTime(), personaId, inscripcionId, null);

        insertar(sql, "IT-P-A-" + System.nanoTime(), personaId, inscripcionId, "2026-10");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertar(sql, "IT-P-B-" + System.nanoTime(), personaId, inscripcionId, "2026-10"));
    }

    // ---------------------------------------------------------------------------------------------------------
    // PERF-01: la pantalla de Pagos pagina en el servidor. Estas consultas HQL solo se validan arrancando el contexto
    // (aqui) y ejecutandolas contra MySQL real; la base compartida puede traer datos de otras pruebas, por eso se aisla
    // con una persona unica y los totales se comparan como DIFERENCIA antes/despues.
    // ---------------------------------------------------------------------------------------------------------

    private Integer crearFactura(Persona persona, String numero, String total, boolean anulada) {
        Factura f = new Factura();
        f.setNumeroFactura(numero);
        f.setFechaEmision(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        f.setPersona(persona);
        f.setTotal(new BigDecimal(total));
        f.setAnulada(anulada);
        return facturaRepository.save(f).getId();
    }

    private void pagar(Integer facturaId, String monto, Integer tipoPagoId, Integer metodoPagoId) {
        PagoDTO dto = new PagoDTO();
        dto.setFacturaId(facturaId);
        dto.setTipoPagoId(tipoPagoId);
        dto.setMetodoPagoId(metodoPagoId);
        dto.setFecha(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        dto.setEstado("Pagado");
        dto.setMonto(new BigDecimal(monto));
        pagoService.registrarPago(dto);
    }

    @Test
    void pantallaDePagosPaginaFiltraYTotalizaComoElDetalle() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer tipoPagoId = TenantContext.runAs(2, () -> tipoPagoRepository.findAll().get(0).getId());
        final Integer metodoPagoId = TenantContext.runAs(2, () -> metodoPagoRepository.findAll().get(0).getId());

        Map<String, Object> antes = TenantContext.runAs(2, () -> pagoService.resumen());

        // F1 pagada completa (sin saldo), F2 con abono (saldo 150), F3 sin pagos (saldo 300), F4 anulada (no cuenta).
        TenantContext.runAs(2, () -> {
            Persona p = new Persona();
            p.setNombre("ItPagos");
            p.setApellidos(sufijo);
            p = personaRepository.save(p);
            Integer f1 = crearFactura(p, "ITP-" + sufijo + "-1", "100.00", false);
            Integer f2 = crearFactura(p, "ITP-" + sufijo + "-2", "200.00", false);
            crearFactura(p, "ITP-" + sufijo + "-3", "300.00", false);
            crearFactura(p, "ITP-" + sufijo + "-4", "400.00", true);
            pagar(f1, "100.00", tipoPagoId, metodoPagoId);
            pagar(f2, "50.00", tipoPagoId, metodoPagoId);
        });

        // --- Totales de las tarjetas: la diferencia debe ser exactamente lo creado.
        Map<String, Object> despues = TenantContext.runAs(2, () -> pagoService.resumen());
        BigDecimal dRecaudado = ((BigDecimal) despues.get("totalRecaudado")).subtract((BigDecimal) antes.get("totalRecaudado"));
        BigDecimal dPendiente = ((BigDecimal) despues.get("totalPendiente")).subtract((BigDecimal) antes.get("totalPendiente"));
        assertEquals(0, new BigDecimal("150.00").compareTo(dRecaudado), "recaudado: 100 + 50");
        assertEquals(0, new BigDecimal("450.00").compareTo(dPendiente), "pendiente: 150 (F2) + 300 (F3); F1 pagada y F4 anulada no cuentan");

        // --- Facturas con saldo: solo F2 y F3 de esta persona.
        PaginaDTO<FacturaResponseDTO> conSaldo = TenantContext.runAs(2, () -> facturaService.listarConSaldo());
        List<String> numeros = conSaldo.contenido().stream().map(FacturaResponseDTO::getNumeroFactura)
                .filter(n -> n.startsWith("ITP-" + sufijo)).sorted().toList();
        assertEquals(List.of("ITP-" + sufijo + "-2", "ITP-" + sufijo + "-3"), numeros);

        // --- Pagos paginados, aislados con la busqueda por nombre unico.
        PaginaDTO<PagoResponseDTO> todos = TenantContext.runAs(2, () -> pagoService.listarPagina(sufijo, null, null, null, 0, 20));
        assertEquals(2, todos.totalElementos());
        assertEquals(2, todos.contenido().size());
        assertEquals(0, new BigDecimal("50.00").compareTo(todos.contenido().get(0).getMonto()), "el mas reciente primero");

        PaginaDTO<PagoResponseDTO> pagina0 = TenantContext.runAs(2, () -> pagoService.listarPagina(sufijo, null, null, null, 0, 1));
        PaginaDTO<PagoResponseDTO> pagina1 = TenantContext.runAs(2, () -> pagoService.listarPagina(sufijo, null, null, null, 1, 1));
        assertEquals(2, pagina0.totalElementos());
        assertEquals(2, pagina0.totalPaginas());
        assertEquals(1, pagina0.contenido().size());
        assertEquals(1, pagina1.contenido().size());
        assertNotEquals(pagina0.contenido().get(0).getId(), pagina1.contenido().get(0).getId());

        // --- Filtros: por numero de factura, por estado y por rango de fechas.
        assertEquals(1, TenantContext.runAs(2, () -> pagoService.listarPagina("ITP-" + sufijo + "-2", "PAGADO", null, null, 0, 20)).totalElementos());
        assertEquals(0, TenantContext.runAs(2, () -> pagoService.listarPagina(sufijo, "ANULADO", null, null, 0, 20)).totalElementos());
        LocalDate manana = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy().plusDays(1);
        assertEquals(0, TenantContext.runAs(2, () -> pagoService.listarPagina(sufijo, null, manana, null, 0, 20)).totalElementos());
    }

    // ---------------------------------------------------------------------------------------------------------
    // PERF-01 (5b): busqueda ligera y lista minima de deportistas. Las consultas HQL nuevas se validan aqui contra
    // MySQL real (y al arrancar el contexto).
    // ---------------------------------------------------------------------------------------------------------

    @Test
    void busquedaYOpcionesDeDeportistasFiltranPorNombreYPorClub() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer deportistaId = TenantContext.runAs(2, () -> {
            Persona p = new Persona();
            p.setNombre("ItBusca");
            p.setApellidos("Zz" + sufijo);
            p = personaRepository.save(p);
            Deportista d = new Deportista();
            d.setPersona(p);
            d.setEstado(estadoPersonaRepository.findAll().get(0));
            return deportistaRepository.save(d).getId();
        });

        // Por nombre completo parcial, sin distinguir mayusculas.
        List<DeportistaBusquedaDTO> r = TenantContext.runAs(2, () -> consultaService.buscarDeportistas("itbusca zz" + sufijo.toUpperCase(), 6));
        assertEquals(1, r.size());
        assertEquals(deportistaId, r.get(0).deportistaId());
        assertEquals("ItBusca", r.get(0).nombre());

        // Menos de 2 letras: vacio.
        assertTrue(TenantContext.runAs(2, () -> consultaService.buscarDeportistas("i", 6)).isEmpty());

        // El limite se respeta (todos los "ItBusca" que haya, nunca mas de 1 si se pide 1).
        assertTrue(TenantContext.runAs(2, () -> consultaService.buscarDeportistas("ItBusca", 1)).size() <= 1);

        // Otro club NO ve a este deportista (el filtro de club lo pone Hibernate).
        List<DeportistaBusquedaDTO> otroClub = TenantContext.runAs(1, () -> consultaService.buscarDeportistas("zz" + sufijo, 6));
        assertTrue(otroClub.isEmpty(), "el club 1 no debe ver deportistas del club 2");

        // Opciones: incluye al deportista creado, con persona y nombre.
        List<DeportistaOpcionDTO> opciones = TenantContext.runAs(2, () -> consultaService.listarDeportistasOpciones());
        assertTrue(opciones.stream().anyMatch(o -> o.deportistaId().equals(deportistaId) && "ItBusca".equals(o.nombre())));
        assertTrue(TenantContext.runAs(1, () -> consultaService.listarDeportistasOpciones()).stream()
                .noneMatch(o -> o.deportistaId().equals(deportistaId)));
    }

    // ===== TEST-01 (D): exportes y copia de datos aislados por club, y cupo del plan contra BD real =====

    /** Lo sembrado en un club para comprobar que sus datos no aparecen en otro. */
    private record Sembrado(Integer personaId, Integer deportistaId, String apellidos, String numeroFactura,
            String notaCaja, String compradorExterno) {
    }

    /**
     * Siembra en el club indicado: persona + deportista, un acudiente vinculado como principal, una factura con un
     * pago y un cierre de caja. Todo lleva el marcador en el apellido / numero / nota para buscarlo en los CSV.
     */
    private Sembrado sembrarDatosDeExporte(int clubId, String marcador, Integer tipoPagoId, Integer metodoPagoId,
            boolean conCierreDeCaja) {
        final String apellidos = "ItExp" + marcador;
        final String numeroFactura = "ITE-" + marcador;
        final String notaCaja = "ItCaja" + marcador;
        final String compradorExterno = "ItComprador" + marcador;
        final Integer[] ids = new Integer[2];
        TenantContext.runAs(clubId, () -> {
            Persona p = new Persona();
            p.setNombre("Titular");
            p.setApellidos(apellidos);
            p = personaRepository.save(p);
            Deportista d = new Deportista();
            d.setPersona(p);
            d.setEstado(estadoPersonaRepository.findAll().get(0));
            d = deportistaRepository.save(d);
            ids[0] = p.getId();
            ids[1] = d.getId();

            Integer facturaId = crearFactura(p, numeroFactura, "100.00", false);
            pagar(facturaId, "40.00", tipoPagoId, metodoPagoId);
        });
        // Acudiente y vinculo por SQL: las claves foraneas compuestas (club_id, id) los atan al mismo club.
        Integer acudienteId = insertar(
                "INSERT INTO acudientes (club_id, nombre, apellidos, telefono) VALUES (?, 'AcuIt', ?, '3000000000')",
                clubId, "Acu" + apellidos);
        insertar("INSERT INTO deportista_acudientes (club_id, deportista_id, acudiente_id, parentesco, principal) "
                + "VALUES (?, ?, ?, 'Madre', b'1')", clubId, ids[1], acudienteId);
        if (conCierreDeCaja) {
            // REABIERTA (no CERRADA): un dia CERRADO bloquea pagos de ese dia y afectaria a otras pruebas de la clase.
            // Hay un solo cierre por (club, fecha), por eso solo una prueba lo siembra.
            insertar("INSERT INTO cierres_caja (club_id, fecha, estado, total_pagado, efectivo_esperado, nota) "
                    + "VALUES (?, ?, 'REABIERTA', 0, 0, ?)", clubId,
                    java.sql.Date.valueOf(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy()), notaCaja);
        }
        sembrarVentaExterna(clubId, com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy(), compradorExterno,
                "Efectivo", "10.00", false);
        return new Sembrado(ids[0], ids[1], apellidos, numeroFactura, notaCaja, compradorExterno);
    }

    private java.util.Map<String, String> exportesDelClub(int clubId) {
        final LocalDate hoy = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        final LocalDate desde = hoy.minusDays(1);
        final LocalDate hasta = hoy.plusDays(1);
        return TenantContext.runAs(clubId, () -> {
            java.util.Map<String, String> csv = new java.util.LinkedHashMap<>();
            csv.put("deportistas", new String(exportesService.deportistas(), StandardCharsets.UTF_8));
            csv.put("acudientes", new String(exportesService.acudientes(), StandardCharsets.UTF_8));
            csv.put("facturas", new String(exportesService.facturas(desde, hasta), StandardCharsets.UTF_8));
            csv.put("pagos", new String(exportesService.pagos(desde, hasta), StandardCharsets.UTF_8));
            csv.put("cierres_caja", new String(exportesService.cierresCaja(desde, hasta), StandardCharsets.UTF_8));
            csv.put("ventas", new String(exportesService.ventas(desde, hasta), StandardCharsets.UTF_8));
            return csv;
        });
    }

    @Test
    void losExportesDeUnClubNoIncluyenDatosDeOtroClub() {
        final String s = Long.toString(System.nanoTime(), 36);
        // Los catalogos de tipos y metodos de pago son globales: sirven para los dos clubes.
        final Integer tipoPagoId = TenantContext.runAs(2, () -> tipoPagoRepository.findAll().get(0).getId());
        final Integer metodoPagoId = TenantContext.runAs(2, () -> metodoPagoRepository.findAll().get(0).getId());

        Sembrado club1 = sembrarDatosDeExporte(1, "1" + s, tipoPagoId, metodoPagoId, true);
        Sembrado club2 = sembrarDatosDeExporte(2, "2" + s, tipoPagoId, metodoPagoId, true);

        java.util.Map<String, String> csv1 = exportesDelClub(1);
        java.util.Map<String, String> csv2 = exportesDelClub(2);

        // Marcador de cada exporte: apellido (personas), numero de factura (facturas, pagos) y nota (caja).
        java.util.Map<String, java.util.function.Function<Sembrado, String>> marcador = new java.util.LinkedHashMap<>();
        marcador.put("deportistas", Sembrado::apellidos);
        marcador.put("acudientes", Sembrado::apellidos);
        marcador.put("facturas", Sembrado::numeroFactura);
        marcador.put("pagos", Sembrado::numeroFactura);
        marcador.put("cierres_caja", Sembrado::notaCaja);
        marcador.put("ventas", Sembrado::compradorExterno);

        for (var e : marcador.entrySet()) {
            String nombre = e.getKey();
            String propio1 = e.getValue().apply(club1), ajeno1 = e.getValue().apply(club2);
            assertTrue(csv1.get(nombre).contains(propio1), "el exporte '" + nombre + "' del club 1 debe traer sus datos");
            assertFalse(csv1.get(nombre).contains(ajeno1), "el exporte '" + nombre + "' del club 1 NO debe traer datos del club 2");
            assertTrue(csv2.get(nombre).contains(ajeno1), "el exporte '" + nombre + "' del club 2 debe traer sus datos");
            assertFalse(csv2.get(nombre).contains(propio1), "el exporte '" + nombre + "' del club 2 NO debe traer datos del club 1");
        }
    }

    @Test
    void laCopiaDeDatosDelTitularNoCruzaClubesNiMezclaTitulares() {
        final String s = Long.toString(System.nanoTime(), 36);
        final Integer tipoPagoId = TenantContext.runAs(2, () -> tipoPagoRepository.findAll().get(0).getId());
        final Integer metodoPagoId = TenantContext.runAs(2, () -> metodoPagoRepository.findAll().get(0).getId());
        Sembrado club1 = sembrarDatosDeExporte(1, "c1" + s, tipoPagoId, metodoPagoId, false);
        Sembrado club2 = sembrarDatosDeExporte(2, "c2" + s, tipoPagoId, metodoPagoId, false);

        // Un club no puede pedir la copia de una persona de otro club (el id existe, pero no es suyo).
        IllegalArgumentException deClub2EnClub1 = assertThrows(IllegalArgumentException.class,
                () -> TenantContext.runAs(1, () -> copiaDatosService.copia(club2.personaId())));
        assertEquals("Persona no encontrada", deClub2EnClub1.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> TenantContext.runAs(2, () -> copiaDatosService.copia(club1.personaId())));

        // La copia propia trae lo suyo y nada del otro club.
        CopiaDatosService.Copia copia2 = TenantContext.runAs(2, () -> copiaDatosService.copia(club2.personaId()));
        String todo2 = copia2.secciones().stream().flatMap(sec -> sec.filas().stream()).flatMap(List::stream)
                .collect(Collectors.joining("|"));
        assertTrue(todo2.contains(club2.apellidos()), "datos personales del titular");
        assertTrue(todo2.contains("Acu" + club2.apellidos()), "su acudiente");
        assertTrue(todo2.contains(club2.numeroFactura()), "su factura");
        assertFalse(todo2.contains(club1.apellidos()), "nada del titular del otro club");
        assertFalse(todo2.contains(club1.numeroFactura()));
        assertTrue(copia2.secciones().stream().anyMatch(sec -> sec.titulo().startsWith("Historial m")),
                "incluye la seccion de salud, aunque vacia");
    }

    @Test
    void elCupoDelPlanSeExigeEnAltaYReactivacionContraLaBaseReal() {
        final String s = Long.toString(System.nanoTime(), 36);
        final Integer limiteOriginal = jdbc.queryForObject("SELECT limite_deportistas FROM clubes WHERE id = 2", Integer.class);
        final Integer estadoActivo = jdbc.queryForObject("SELECT id FROM estados_persona WHERE estado = 'Activo'", Integer.class);
        final Integer generoId = jdbc.queryForObject("SELECT id FROM generos ORDER BY id LIMIT 1", Integer.class);
        try {
            final long activos = TenantContext.runAs(2, () -> tenantLookup.contarDeportistasActivos(2));

            // 1) Club exactamente lleno: el alta se rechaza y no queda NADA guardado.
            jdbc.update("UPDATE clubes SET limite_deportistas = ? WHERE id = 2", (int) activos);
            int personasAntes = jdbc.queryForObject("SELECT COUNT(*) FROM personas WHERE club_id = 2", Integer.class);
            int usuariosAntes = jdbc.queryForObject("SELECT COUNT(*) FROM usuarios WHERE club_id = 2", Integer.class);
            RuntimeException lleno = assertThrows(RuntimeException.class,
                    () -> TenantContext.runAs(2, () -> personaService.registrarDeportista(dtoCupo("A" + s, estadoActivo, generoId))));
            assertTrue(lleno.getMessage().contains("Tu plan permite hasta " + activos), lleno.getMessage());
            assertEquals(personasAntes, jdbc.queryForObject("SELECT COUNT(*) FROM personas WHERE club_id = 2", Integer.class));
            assertEquals(usuariosAntes, jdbc.queryForObject("SELECT COUNT(*) FROM usuarios WHERE club_id = 2", Integer.class));

            // 2) Con un cupo libre entra uno; con el club otra vez lleno, el siguiente se rechaza.
            jdbc.update("UPDATE clubes SET limite_deportistas = ? WHERE id = 2", (int) activos + 1);
            Deportista a = TenantContext.runAs(2, () -> personaService.registrarDeportista(dtoCupo("B" + s, estadoActivo, generoId)));
            assertNotNull(a.getId());
            assertEquals(activos + 1, (long) TenantContext.runAs(2, () -> tenantLookup.contarDeportistasActivos(2)));
            assertThrows(RuntimeException.class,
                    () -> TenantContext.runAs(2, () -> personaService.registrarDeportista(dtoCupo("C" + s, estadoActivo, generoId))));

            // 3) Retirar libera el cupo: entra otro deportista.
            TenantContext.runAs(2, () -> personaService.eliminarDeportista(a.getId()));
            assertEquals(activos, (long) TenantContext.runAs(2, () -> tenantLookup.contarDeportistasActivos(2)));
            Deportista b = TenantContext.runAs(2, () -> personaService.registrarDeportista(dtoCupo("D" + s, estadoActivo, generoId)));
            assertNotNull(b.getId());

            // 4) Con el club lleno, reactivar al retirado tambien se rechaza y sigue Retirado.
            RuntimeException sinCupo = assertThrows(RuntimeException.class,
                    () -> TenantContext.runAs(2, () -> personaService.reactivarDeportista(a.getId(), "vuelve")));
            assertTrue(sinCupo.getMessage().contains("Tu plan permite hasta"), sinCupo.getMessage());
            assertEquals("Retirado", jdbc.queryForObject(
                    "SELECT ep.estado FROM deportistas d JOIN estados_persona ep ON ep.id = d.estado_id WHERE d.id = ?",
                    String.class, a.getId()));

            // 5) Si el limite sube, la reactivacion pasa.
            jdbc.update("UPDATE clubes SET limite_deportistas = ? WHERE id = 2", (int) activos + 2);
            TenantContext.runAs(2, () -> personaService.reactivarDeportista(a.getId(), "vuelve"));
            assertEquals("Activo", jdbc.queryForObject(
                    "SELECT ep.estado FROM deportistas d JOIN estados_persona ep ON ep.id = d.estado_id WHERE d.id = ?",
                    String.class, a.getId()));
        } finally {
            jdbc.update("UPDATE clubes SET limite_deportistas = ? WHERE id = 2", limiteOriginal);
        }
    }

    private DeportistaDTO dtoCupo(String sufijo, Integer estadoId, Integer generoId) {
        DeportistaDTO d = new DeportistaDTO();
        d.setNombre("ItCupo");
        d.setApellidos("Z" + sufijo);
        d.setNumeroDocumento("IT" + sufijo);
        d.setTipoDocumento("CC");
        d.setFechaNacimiento(LocalDate.of(2000, 1, 1));
        d.setGeneroId(generoId);
        d.setEstadoId(estadoId);
        return d;
    }

    // ---------------------------------------------------------------------------------------------------------
    // PERF-02: cache de autorizacion. Se MIDE cuantas sentencias SQL cuesta autorizar, y se comprueba que los cambios
    // que afectan al acceso se notan al instante (sin esperar los 30 s del TTL).
    // ---------------------------------------------------------------------------------------------------------

    private Integer crearRolDelClub2(String nombre, Permiso conPermiso) {
        return TenantContext.runAs(2, () -> {
            Rol r = new Rol();
            r.setNombre(nombre);
            r.setPermisos(conPermiso == null ? new java.util.HashSet<>() : new java.util.HashSet<>(java.util.Set.of(conPermiso)));
            return rolRepository.save(r).getId();
        });
    }

    private Integer crearUsuarioDelClub2(Integer rolId) {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        return TenantContext.runAs(2, () -> {
            Usuario u = new Usuario();
            u.setUsername("it-aut-" + sufijo);
            u.setEmail("it-aut-" + sufijo + "@example.com");
            u.setPasswordHash("no-se-usa");
            u.setRol(rolRepository.findById(rolId).orElseThrow());
            return usuarioService.crear(u).getId();
        });
    }

    /** S3: los intentos de clave fallidos en paralelo se cuentan todos y el maximo bloquea la cuenta (contador atomico). */
    @Test
    void intentosFallidosEnParaleloSeCuentanTodosYBloquean() throws Exception {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final String email = "it-lock-" + sufijo + "@example.com";
        final Long usuarioId = TenantContext.runAs(2, () -> {
            Usuario u = new Usuario();
            u.setUsername("it-lock-" + sufijo);
            u.setEmail(email);
            u.setPasswordHash(org.springframework.security.crypto.bcrypt.BCrypt.hashpw("Correcta12345", org.springframework.security.crypto.bcrypt.BCrypt.gensalt(4)));
            return Long.valueOf(userRepository.save(u).getId());
        });
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch salida = new CountDownLatch(1);
            List<Future<?>> trabajos = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                trabajos.add(pool.submit(() -> {
                    salida.await();
                    TenantContext.runAs(2, () -> {
                        return authService.authenticate(email, "mala-" + Thread.currentThread().getId());
                    });
                    return null;
                }));
            }
            salida.countDown();
            for (Future<?> t : trabajos) {
                t.get(60, TimeUnit.SECONDS);
            }
            Map<String, Object> fila = jdbc.queryForMap(
                    "SELECT intentos_fallidos, bloqueado FROM usuarios WHERE id = ?", usuarioId);
            // 8 intentos, maximo 5: los 5 primeros cuentan y bloquean; los demas llegan con la cuenta ya bloqueada.
            assertEquals(5, ((Number) fila.get("intentos_fallidos")).intValue(), "ningun intento se pierde ni se pasa del maximo");
            assertTrue(Boolean.TRUE.equals(fila.get("bloqueado")) || "1".equals(String.valueOf(fila.get("bloqueado"))),
                    "la cuenta debia quedar bloqueada");
        } finally {
            pool.shutdownNow();
            jdbc.update("DELETE FROM usuarios WHERE id = ?", usuarioId);
        }
    }

    @Test
    void autorizarUnaPeticionRepetidaNoVuelveALaBaseDeDatos() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Permiso permiso = permisoRepository.findAll().get(0);
        final Integer rolId = crearRolDelClub2("IT-rol-" + sufijo, permiso);
        final Integer usuarioId = crearUsuarioDelClub2(rolId);
        org.hibernate.stat.Statistics st = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        AutorizacionCache.olvidarTodo();

        long a0 = st.getPrepareStatementCount();
        boolean primera = TenantContext.runAs(2, () -> authService.tienePermiso(usuarioId, permiso.getNombre()));
        long a1 = st.getPrepareStatementCount();
        boolean segunda = TenantContext.runAs(2, () -> authService.tienePermiso(usuarioId, permiso.getNombre()));
        boolean existe = TenantContext.runAs(2, () -> usuarioService.permisosVigentes(usuarioId).isPresent());   // lo que hace el filtro
        long a2 = st.getPrepareStatementCount();

        assertTrue(primera && segunda && existe);
        System.out.println("PERF-02: autorizar la 1.a vez = " + (a1 - a0) + " sentencias SQL; las siguientes = " + (a2 - a1));
        assertTrue(a1 - a0 >= 1, "la primera vez debe consultar la base de datos");
        assertEquals(0, a2 - a1, "con el cache, repetir la autorizacion NO debe tocar la base de datos");
    }

    @Test
    void cambiarElRolDeUnUsuarioSeNotaAlInstante() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Permiso permiso = permisoRepository.findAll().get(0);
        final Integer conPermiso = crearRolDelClub2("IT-con-" + sufijo, permiso);
        final Integer sinPermiso = crearRolDelClub2("IT-sin-" + sufijo, null);
        final Integer usuarioId = crearUsuarioDelClub2(conPermiso);

        assertTrue(TenantContext.runAs(2, () -> authService.tienePermiso(usuarioId, permiso.getNombre())));   // queda en cache

        TenantContext.runAs(2, () -> usuarioService.asignarRol(usuarioId, sinPermiso));

        assertFalse(TenantContext.runAs(2, () -> authService.tienePermiso(usuarioId, permiso.getNombre())),
                "quitar el permiso debe notarse ya, no a los 30 s");
        TenantContext.runAs(2, () -> usuarioService.asignarRol(usuarioId, conPermiso));
        assertTrue(TenantContext.runAs(2, () -> authService.tienePermiso(usuarioId, permiso.getNombre())));
    }

    @Test
    void eliminarUnUsuarioLoDejaSinAccesoAlInstante() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Permiso permiso = permisoRepository.findAll().get(0);
        final Integer usuarioId = crearUsuarioDelClub2(crearRolDelClub2("IT-del-" + sufijo, permiso));

        assertTrue(TenantContext.runAs(2, () -> usuarioService.permisosVigentes(usuarioId).isPresent()));   // queda en cache

        TenantContext.runAs(2, () -> usuarioService.eliminar(usuarioId));

        assertTrue(TenantContext.runAs(2, () -> usuarioService.permisosVigentes(usuarioId).isEmpty()),
                "un usuario eliminado no debe seguir autenticandose por el cache");
        assertFalse(TenantContext.runAs(2, () -> authService.tienePermiso(usuarioId, permiso.getNombre())));
    }

    @Test
    void elCacheNoMezclaClubesConElMismoIdDeUsuario() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Permiso permiso = permisoRepository.findAll().get(0);
        final Integer usuarioId = crearUsuarioDelClub2(crearRolDelClub2("IT-club-" + sufijo, permiso));

        assertTrue(TenantContext.runAs(2, () -> usuarioService.permisosVigentes(usuarioId).isPresent()));
        // Desde el club 1 ese usuario NO existe (filtro de club de Hibernate): el cache del club 2 no debe responder por el.
        assertTrue(TenantContext.runAs(1, () -> usuarioService.permisosVigentes(usuarioId).isEmpty()));
    }

    // ---- Administracion de planes (V71) ----

    private Integer planDeLaPrueba(String codigo, String precio) {
        adminPlanes.crear(new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PlanRequest(codigo, "Plan IT",
                50, null, new BigDecimal(precio), 0, null, null, null, null, null));
        return jdbc.queryForObject("SELECT id FROM planes_saas WHERE codigo = ?", Integer.class, codigo);
    }

    private Integer clubDeLaPrueba(Integer planId, String slug) {
        jdbc.update("INSERT INTO clubes (nombre, slug, plan_id, estado_suscripcion) VALUES (?, ?, ?, 'ACTIVA')",
                "Club " + slug, slug, planId);
        return jdbc.queryForObject("SELECT id FROM clubes WHERE slug = ?", Integer.class, slug);
    }

    /** Los clubes de estas pruebas se borran: otra prueba cuenta los clubes de la base compartida. */
    private void limpiarPlanDeLaPrueba(Integer planId) {
        jdbc.update("DELETE FROM clubes_caracteristicas_transicion WHERE club_id IN (SELECT id FROM clubes WHERE plan_id = ?)", planId);
        jdbc.update("DELETE FROM clubes WHERE plan_id = ?", planId);
        jdbc.update("DELETE FROM planes_caracteristicas WHERE plan_id = ?", planId);
        jdbc.update("DELETE FROM planes_saas WHERE id = ?", planId);
    }

    @Test
    void unCambioDePrecioPersonalizadoSoloLlegaALosClubesElegidos() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer planId = planDeLaPrueba("it_" + sufijo, "100000");
        try {
            final Integer elegido = clubDeLaPrueba(planId, "it-a-" + sufijo);
            final Integer otro = clubDeLaPrueba(planId, "it-b-" + sufijo);

            adminPlanes.actualizar(planId, new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PlanRequest(null,
                    null, null, null, new BigDecimal("120000"), null, null, null, null, null,
                    new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.Alcance("PERSONALIZADO", List.of(elegido))));

            assertEquals(0, new BigDecimal("120000").compareTo(suscripcionService.resumen(elegido).precioMensual()));
            assertEquals(0, new BigDecimal("100000").compareTo(suscripcionService.resumen(otro).precioMensual()),
                    "el club no elegido conserva el precio anterior");
            assertEquals(0, new BigDecimal("120000").compareTo(suscripcionService.resumen(otro).precioPlan()));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM historial_tarifas WHERE tipo = 'CLUB' AND referencia_id = ? "
                    + "AND campo = 'precio_pactado'", Integer.class, otro));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM historial_tarifas WHERE tipo = 'PLAN' AND referencia_id = ? "
                    + "AND campo = 'precio_mensual' AND alcance = 'PERSONALIZADO'", Integer.class, planId));
        } finally {
            limpiarPlanDeLaPrueba(planId);
        }
    }

    @Test
    void unCambioDePrecioDeUnPaqueteSoloANuevosCongelaElPrecioDeLosClubesQueLoTienen() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer planId = planDeLaPrueba("it_" + sufijo, "100000");
        try {
            adminPlanes.crearPaquete(planId, new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PaqueteRequest(
                    "+10", 10, new BigDecimal("30000"), null, null));
            final Integer paqueteId = jdbc.queryForObject("SELECT id FROM paquetes_deportistas_saas WHERE plan_id = ?",
                    Integer.class, planId);
            final Integer club = clubDeLaPrueba(planId, "it-q-" + sufijo);
            jdbc.update("INSERT INTO clubes_paquetes_deportistas (club_id, paquete_id, cantidad, fecha_inicio) VALUES (?, ?, 1, "
                    + "CURRENT_DATE)", club, paqueteId);

            adminPlanes.actualizarPaquete(paqueteId, new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PaqueteRequest(
                    null, null, new BigDecimal("45000"), null,
                    new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.Alcance("NUEVOS", null)));

            assertEquals(0, new BigDecimal("30000").compareTo(jdbc.queryForObject(
                    "SELECT precio_acordado FROM clubes_paquetes_deportistas WHERE club_id = ?", BigDecimal.class, club)),
                    "el club que ya tenia el paquete conserva su precio");
            assertEquals(0, new BigDecimal("45000").compareTo(jdbc.queryForObject(
                    "SELECT precio_mensual FROM paquetes_deportistas_saas WHERE id = ?", BigDecimal.class, paqueteId)));
        } finally {
            jdbc.update("DELETE FROM clubes_paquetes_deportistas WHERE paquete_id IN (SELECT id FROM paquetes_deportistas_saas "
                    + "WHERE plan_id = ?)", planId);
            jdbc.update("DELETE FROM paquetes_deportistas_saas WHERE plan_id = ?", planId);
            limpiarPlanDeLaPrueba(planId);
        }
    }

    @Test
    void lasExcepcionesDeUnClubPrevalecenSobreSuPlanYExigenMotivo() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer planId = planDeLaPrueba("it_" + sufijo, "100000");
        try {
            final Integer club = clubDeLaPrueba(planId, "it-e-" + sufijo);
            var inicial = adminPlanes.excepciones(club).stream().filter(f -> f.codigo().equals("VIAJES")).findFirst().orElseThrow();
            assertFalse(inicial.efectiva(), "el plan nuevo no trae la funcion");

            assertThrows(RuntimeException.class, () -> adminPlanes.fijarExcepcion(club, "VIAJES", true, "  "));
            var conExcepcion = adminPlanes.fijarExcepcion(club, "VIAJES", true, "cortesia de lanzamiento").stream()
                    .filter(f -> f.codigo().equals("VIAJES")).findFirst().orElseThrow();
            assertTrue(conExcepcion.efectiva());
            assertEquals("cortesia de lanzamiento", conExcepcion.motivo());

            var devuelta = adminPlanes.fijarExcepcion(club, "VIAJES", null, null).stream()
                    .filter(f -> f.codigo().equals("VIAJES")).findFirst().orElseThrow();
            assertFalse(devuelta.efectiva());
            assertNull(devuelta.excepcion());
            assertThrows(RuntimeException.class, () -> adminPlanes.excepciones(1), "el club de la plataforma no tiene excepciones");
        } finally {
            jdbc.update("DELETE FROM clubes_caracteristicas WHERE club_id IN (SELECT id FROM clubes WHERE plan_id = ?)", planId);
            limpiarPlanDeLaPrueba(planId);
        }
    }

    @Test
    void noSePuedeCrearUnPlanConUnCodigoRepetidoNiInvalido() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer planId = planDeLaPrueba("it_" + sufijo, "100000");
        try {
            assertThrows(RuntimeException.class, () -> planDeLaPrueba("it_" + sufijo, "100000"));
            assertThrows(RuntimeException.class, () -> planDeLaPrueba("Con Espacios", "100000"));
        } finally {
            limpiarPlanDeLaPrueba(planId);
        }
    }

    @Test
    void unCambioDePrecioATodosNoTocaLoPactadoConUnClub() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer planId = planDeLaPrueba("it_" + sufijo, "100000");
        try {
            final Integer pactado = clubDeLaPrueba(planId, "it-p-" + sufijo);
            final Integer normal = clubDeLaPrueba(planId, "it-n-" + sufijo);
            suscripcionService.actualizar(pactado, new com.varcal.cheermanager.Service.Clubes.SuscripcionService.ActualizarRequest(
                    null, null, null, null, null, null, null, null, new BigDecimal("80000"), null));

            adminPlanes.actualizar(planId, new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PlanRequest(null,
                    null, null, null, new BigDecimal("130000"), null, null, null, null, null,
                    new com.varcal.cheermanager.Service.Clubes.AdminPlanesService.Alcance("TODOS", null)));

            assertEquals(0, new BigDecimal("80000").compareTo(suscripcionService.resumen(pactado).precioMensual()));
            assertEquals(0, new BigDecimal("130000").compareTo(suscripcionService.resumen(normal).precioMensual()));
        } finally {
            limpiarPlanDeLaPrueba(planId);
        }
    }

    @Test
    void quitarUnaFuncionAUnPlanDejaALosClubesEnSoloLecturaYAgregarlaLaLevanta() {
        final String sufijo = Long.toString(System.nanoTime(), 36);
        final Integer planId = planDeLaPrueba("it_" + sufijo, "100000");
        try {
            final Integer club = clubDeLaPrueba(planId, "it-f-" + sufijo);

            adminPlanes.fijarFuncionDelPlan(planId, "VIAJES", true);
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM clubes_caracteristicas_transicion WHERE club_id = ?",
                    Integer.class, club));

            assertEquals(1, adminPlanes.fijarFuncionDelPlan(planId, "VIAJES", false).clubesAfectados());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM clubes_caracteristicas_transicion WHERE club_id = ? "
                    + "AND caracteristica = 'VIAJES'", Integer.class, club));

            adminPlanes.fijarFuncionDelPlan(planId, "VIAJES", true);
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM clubes_caracteristicas_transicion WHERE club_id = ?",
                    Integer.class, club));
        } finally {
            limpiarPlanDeLaPrueba(planId);
        }
    }
}
