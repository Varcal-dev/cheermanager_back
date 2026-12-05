package com.varcal.cheermanager.Service.Contabilidad;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.PagoTercero;
import com.varcal.cheermanager.Models.Gastos.Soporte;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.Service.Gastos.SoporteService;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.EgresoRequest;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService.TrasladoRequest;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Gastos.PagoAplicacionRepository;
import com.varcal.cheermanager.repository.Gastos.PagoTerceroRepository;
import com.varcal.cheermanager.repository.Gastos.SoporteRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.TesoreriaFalsa;

/** F1 1.7b: el paquete mensual. Sin base de datos ni disco: los soportes se sirven desde memoria. */
class PaqueteContableTest {
    static final LocalDate NOV = LocalDate.of(2026, 11, 15);

    TesoreriaFalsa t;
    PaqueteContableService svc;
    final List<Obligacion> gastos = new ArrayList<>();
    final List<PagoTercero> pagos = new ArrayList<>();
    final List<Soporte> soportes = new ArrayList<>();
    final Map<Integer, byte[]> archivos = new HashMap<>();
    Integer banco, caja;

    Soporte soporte(int id, String tipo, int entidad, String nombre, byte[] datos, boolean retirado) {
        Soporte s = new Soporte();
        s.setId(id); s.setEntidadTipo(tipo); s.setEntidadId(entidad); s.setNombreOriginal(nombre); s.setTipoMime("application/pdf");
        s.setTamano(datos.length); s.setSha256("x"); s.setRuta("r"); s.setRetirado(retirado);
        soportes.add(s);
        archivos.put(id, datos);
        return s;
    }

    @BeforeEach
    void preparar() {
        t = new TesoreriaFalsa(true);
        banco = t.cuenta("Banco principal").getId();
        caja = t.cuenta("Caja general").getId();
        Tercero prov = new Tercero();
        prov.setId(5); prov.setNombre("Arriendos SAS"); prov.setNumeroDocumento("900123456"); prov.setClase("PROVEEDOR");
        t.terceros.add(prov);

        var obRepo = Fakes.proxy(ObligacionRepository.class, new Repo().on("delMes", a -> gastos.stream()
                .filter(o -> !o.getFechaEmision().isBefore((LocalDate) a[0]) && !o.getFechaEmision().isAfter((LocalDate) a[1])).toList()));
        var pagoRepo = Fakes.proxy(PagoTerceroRepository.class, new Repo().on("delMes", a -> pagos.stream()
                .filter(p -> !p.getFecha().isBefore((LocalDate) a[0]) && !p.getFecha().isAfter((LocalDate) a[1])).toList()));
        var apRepo = Fakes.proxy(PagoAplicacionRepository.class, new Repo()
                .on("aplicadoPorObligacion", a -> List.<Object[]>of(new Object[] { 1, new BigDecimal("20000") }))
                .on("aplicadoPorPago", a -> List.<Object[]>of()));
        var sopRepo = Fakes.proxy(SoporteRepository.class, new Repo().on("findByEntidadTipoAndEntidadIdInOrderByIdAsc", a -> soportes.stream()
                .filter(s -> s.getEntidadTipo().equals(a[0]) && ((java.util.Collection<?>) a[1]).contains(s.getEntidadId())).toList()));
        var terRepo = Fakes.proxy(TerceroRepository.class, new Repo().on("findAll", a -> t.terceros));
        var catRepo = Fakes.proxy(CategoriaGastoRepository.class, new Repo().on("findAll", a -> t.categorias));
        var soporteSvc = new SoporteService(null, null, null, null, null) {
            @Override
            public Descarga descargar(Integer id) {
                byte[] b = archivos.get(id);
                if (b == null) throw new IllegalStateException("El archivo no existe");
                return new Descarga(soportes.stream().filter(s -> s.getId().equals(id)).findFirst().get(), b);
            }
        };
        var flujo = new FlujoCajaService(t.movRepo, t.cuentaRepo, catRepo);
        svc = new PaqueteContableService(t.periodos.servicio, flujo, obRepo, pagoRepo, apRepo, t.movRepo, sopRepo, soporteSvc, terRepo, catRepo,
                t.cuentaRepo, new AuditoriaService());
    }

    Obligacion gasto(int id, String total, String tipoSoporte, boolean anulada) {
        Obligacion o = new Obligacion();
        o.setId(id); o.setTerceroId(5); o.setConcepto("Arriendo sede"); o.setFechaEmision(NOV); o.setFechaVencimiento(NOV.plusDays(10));
        o.setSubtotal(new BigDecimal(total)); o.setIva(BigDecimal.ZERO); o.setRetenciones(BigDecimal.ZERO); o.setTotal(new BigDecimal(total));
        o.setTipoSoporte(tipoSoporte); o.setAnulada(anulada); o.setEstadoAprobacion("APROBADA");
        gastos.add(o);
        return o;
    }

    Map<String, byte[]> abrir(byte[] zip) throws Exception {
        Map<String, byte[]> r = new java.util.LinkedHashMap<>();
        try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var e = in.getNextEntry(); e != null; e = in.getNextEntry()) r.put(e.getName(), in.readAllBytes());
        }
        return r;
    }

    static String texto(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }

    @Test
    void soloSeDescargaUnMesEntregado() {
        var ex = assertThrows(IllegalArgumentException.class, () -> svc.generar("2026-11"));
        assertTrue(ex.getMessage().contains("mes entregado"));
        t.periodos.entregado("2026-11");
        assertDoesNotThrow(() -> svc.generar("2026-11"));
    }

    @Test
    void elNombreLlevaLaVersionDeLaEntrega() {
        t.periodos.entregado("2026-11");
        assertEquals("paquete-contable-2026-11-v1.zip", svc.generar("2026-11").nombre());
    }

    @Test
    void traeLosArchivosEsperadosYElManifiestoCoincide() throws Exception {
        t.servicio.registrarEgreso(new EgresoRequest(banco, new BigDecimal("50000"), NOV, "Arriendo", null));
        gasto(1, "50000", "CUENTA_COBRO", false);
        t.periodos.entregado("2026-11");
        var z = abrir(svc.generar("2026-11").contenido());
        for (String n : List.of("LEEME.txt", "flujo_caja.csv", "movimientos.csv", "gastos.csv", "pagos_terceros.csv", "terceros.csv", "categorias.csv", "soportes.csv", "manifiesto.csv")) {
            assertTrue(z.containsKey(n), n);
        }
        String manifiesto = texto(z.get("manifiesto.csv"));
        assertTrue(manifiesto.contains("gastos.csv;"));
        assertTrue(texto(z.get("LEEME.txt")).contains("PROVISIONALES"));
        assertTrue(texto(z.get("LEEME.txt")).contains("no contable"));
        assertTrue(texto(z.get("gastos.csv")).contains("900123456"));
        assertTrue(texto(z.get("terceros.csv")).contains("Arriendos SAS"));
    }

    @Test
    void elFlujoDelPaqueteCuadraConLosSaldosPorCuenta() throws Exception {
        t.servicio.registrarIngreso("PAGO", 1, 2, new BigDecimal("200000"), NOV, "Pago factura 1");
        t.servicio.registrarEgreso(new EgresoRequest(banco, new BigDecimal("50000"), NOV, "Arriendo", null));
        t.servicio.registrarTraslado(new TrasladoRequest(caja, banco, new BigDecimal("5000"), NOV, "Consignación"));
        t.periodos.entregado("2026-11");
        var z = abrir(svc.generar("2026-11").contenido());
        String flujo = texto(z.get("flujo_caja.csv"));
        String[] filas = flujo.trim().split("\r\n");
        assertTrue(filas.length >= 3);
        for (int i = 1; i < filas.length; i++) {
            assertTrue(filas[i].endsWith(";SI"), "la fila no cuadra: " + filas[i]);
        }
        // y el saldo final de cada cuenta del paquete es el saldo de Tesoreria
        for (var c : t.servicio.listarCuentas()) {
            String fila = java.util.Arrays.stream(filas).filter(f -> f.contains(c.nombre())).findFirst().orElseThrow();
            assertTrue(fila.contains(";" + c.saldo().stripTrailingZeros().toPlainString() + ";"), fila);
        }
    }

    @Test
    void losAnuladosVienenMarcadosYLosDeOtroMesNoEntran() throws Exception {
        t.servicio.registrarEgreso(new EgresoRequest(banco, new BigDecimal("40000"), NOV, "Arriendo", null));
        t.servicio.registrarEgreso(new EgresoRequest(banco, new BigDecimal("9000"), NOV, "Error", null));
        t.servicio.anularMovimiento(t.movimientos.get(1).getId(), "Error de digitación");
        t.servicio.registrarEgreso(new EgresoRequest(banco, new BigDecimal("7000"), LocalDate.of(2026, 12, 2), "Diciembre", null));
        t.periodos.entregado("2026-11");
        String mov = texto(abrir(svc.generar("2026-11").contenido()).get("movimientos.csv"));
        assertTrue(mov.contains("Error de digitación"));
        assertTrue(mov.contains(";SI;Error de digitación"));
        assertFalse(mov.contains("Diciembre"));
    }

    @Test
    void incluyeLosSoportesDelMesYMarcaRetiradosYNoDisponibles() throws Exception {
        gasto(1, "50000", "CUENTA_COBRO", false);
        gasto(2, "30000", "SIN_SOPORTE", false);
        soporte(10, "OBLIGACION", 1, "cuenta cobro ñandú.pdf", "%PDF-uno".getBytes(), false);
        soporte(11, "OBLIGACION", 1, "viejo.pdf", "%PDF-dos".getBytes(), true);
        Soporte perdido = soporte(12, "OBLIGACION", 2, "perdido.pdf", "x".getBytes(), false);
        archivos.remove(perdido.getId());
        soporte(13, "OBLIGACION", 99, "de otro gasto.pdf", "%PDF".getBytes(), false); // gasto de otro mes
        t.periodos.entregado("2026-11");
        var z = abrir(svc.generar("2026-11").contenido());
        var rutas = z.keySet().stream().filter(k -> k.startsWith("soportes/")).toList();
        assertEquals(1, rutas.size());
        assertEquals("soportes/OBLIGACION-1/10_cuenta_cobro__and_.pdf".replace("__and_", "_ñandú".replaceAll("[^A-Za-z0-9._-]", "_")), rutas.get(0));
        String indice = texto(z.get("soportes.csv"));
        assertTrue(indice.contains("INCLUIDO"));
        assertTrue(indice.contains("RETIRADO"));
        assertTrue(indice.contains("NO_DISPONIBLE"));
        assertFalse(indice.contains("de otro gasto"));
        String leeme = texto(z.get("LEEME.txt"));
        assertTrue(leeme.contains("Gastos vigentes marcados SIN_SOPORTE: 1"));
        assertTrue(leeme.contains("Soporte 12"));
        assertTrue(texto(z.get("gastos.csv")).contains(rutas.get(0)));
    }

    @Test
    void elNombreDelSoporteNoPuedeSalirDeLaCarpeta() {
        assertEquals("passwd", PaqueteContableService.limpiarNombre("../../etc/passwd"));
        assertEquals("archivo", PaqueteContableService.limpiarNombre(".."));
        assertEquals("a_b_.pdf", PaqueteContableService.limpiarNombre("a b;.pdf"));
    }

    @Test
    void unaCeldaConFormulaSeNeutraliza() throws Exception {
        t.servicio.registrarEgreso(new EgresoRequest(banco, new BigDecimal("1000"), NOV, "=HYPERLINK(\"http://x\")", null));
        t.periodos.entregado("2026-11");
        String mov = texto(abrir(svc.generar("2026-11").contenido()).get("movimientos.csv"));
        assertFalse(mov.contains(";=HYPERLINK"));
        assertTrue(mov.contains("'=HYPERLINK"));
    }

    @Test
    void elMismoMesGeneraElMismoContenido() throws Exception {
        gasto(1, "50000", "CUENTA_COBRO", false);
        t.periodos.entregado("2026-11");
        var a = abrir(svc.generar("2026-11").contenido());
        var b = abrir(svc.generar("2026-11").contenido());
        for (String n : a.keySet()) {
            if (!n.equals("LEEME.txt") && !n.equals("manifiesto.csv")) assertArrayEquals(a.get(n), b.get(n), n);
        }
    }
}
