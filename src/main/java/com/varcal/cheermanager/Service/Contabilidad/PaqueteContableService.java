package com.varcal.cheermanager.Service.Contabilidad;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Funcionalidad.Auditoria;
import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.Obligacion;
import com.varcal.cheermanager.Models.Gastos.PagoTercero;
import com.varcal.cheermanager.Models.Gastos.Soporte;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Models.Contabilidad.PeriodoContable;
import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.Service.Gastos.SoporteService;
import com.varcal.cheermanager.Service.Importacion.CsvUtil;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Gastos.PagoAplicacionRepository;
import com.varcal.cheermanager.repository.Gastos.PagoTerceroRepository;
import com.varcal.cheermanager.repository.Gastos.SoporteRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Tesoreria.CuentaDineroRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;

/**
 * Paquete mensual para el contador (F1 1.7b): un ZIP con los datos del mes en CSV y los soportes. Solo se arma para un
 * mes ENTREGADO y lleva la version de esa entrega. Los CSV usan el mismo formato que los demas exportes del sistema
 * (UTF-8 con BOM, separador ";"). Las columnas son PROVISIONALES hasta que el contador las valide con su software.
 */
@Service
public class PaqueteContableService {
    public static final long MAXIMO_BYTES = 150L * 1024 * 1024;

    public record Paquete(String nombre, byte[] contenido) {
    }

    private final PeriodoContableService periodos;
    private final FlujoCajaService flujo;
    private final ObligacionRepository obligaciones;
    private final PagoTerceroRepository pagosTercero;
    private final PagoAplicacionRepository aplicaciones;
    private final MovimientoDineroRepository movimientos;
    private final SoporteRepository soportes;
    private final SoporteService soporteService;
    private final TerceroRepository terceros;
    private final CategoriaGastoRepository categorias;
    private final CuentaDineroRepository cuentas;
    private final AuditoriaService auditoria;

    public PaqueteContableService(PeriodoContableService periodos, FlujoCajaService flujo, ObligacionRepository obligaciones,
                                  PagoTerceroRepository pagosTercero, PagoAplicacionRepository aplicaciones,
                                  MovimientoDineroRepository movimientos, SoporteRepository soportes, SoporteService soporteService,
                                  TerceroRepository terceros, CategoriaGastoRepository categorias, CuentaDineroRepository cuentas,
                                  AuditoriaService auditoria) {
        this.periodos = periodos;
        this.flujo = flujo;
        this.obligaciones = obligaciones;
        this.pagosTercero = pagosTercero;
        this.aplicaciones = aplicaciones;
        this.movimientos = movimientos;
        this.soportes = soportes;
        this.soporteService = soporteService;
        this.terceros = terceros;
        this.categorias = categorias;
        this.cuentas = cuentas;
        this.auditoria = auditoria;
    }

    private static String s(Object o) {
        return o == null ? "" : o.toString();
    }

    private static String num(BigDecimal b) {
        return b == null ? "0" : b.stripTrailingZeros().scale() < 0 ? b.setScale(0).toPlainString() : b.stripTrailingZeros().toPlainString();
    }

    private static String sino(Boolean b) {
        return Boolean.TRUE.equals(b) ? "SI" : "NO";
    }

    private static List<String> fila(Object... v) {
        List<String> r = new ArrayList<>();
        for (Object o : v) r.add(o instanceof BigDecimal b ? num(b) : s(o));
        return r;
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Nombre seguro para el ZIP: solo letras, digitos, punto, guion y guion bajo. */
    static String limpiarNombre(String n) {
        String base = n == null ? "archivo" : n.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        String limpio = base.replaceAll("[^A-Za-z0-9._-]", "_");
        if (limpio.isBlank() || limpio.replace(".", "").isEmpty()) limpio = "archivo";
        return limpio.length() > 80 ? limpio.substring(limpio.length() - 80) : limpio;
    }

    private static class Salida {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8);
        final List<List<String>> manifiesto = new ArrayList<>();
        long total;

        void agregar(String ruta, byte[] datos) throws IOException {
            total += datos.length;
            if (total > MAXIMO_BYTES) {
                throw new IllegalArgumentException("El paquete supera el tamaño máximo permitido (" + (MAXIMO_BYTES / 1024 / 1024)
                        + " MB). Pide los soportes por separado");
            }
            ZipEntry e = new ZipEntry(ruta);
            e.setTime(0L); // mismo contenido => mismo ZIP
            zip.putNextEntry(e);
            zip.write(datos);
            zip.closeEntry();
            manifiesto.add(fila(ruta, datos.length, sha256(datos)));
        }
    }

    @Transactional(readOnly = true)
    public Paquete generar(String periodo) {
        YearMonth ym = PeriodoContableService.parsear(periodo);
        var estado = periodos.estado(ym.toString());
        if (!PeriodoContable.ENTREGADO.equals(estado.estado())) {
            throw new IllegalArgumentException("El paquete solo se descarga de un mes entregado al contador. Entrega el mes " + ym + " primero");
        }
        var desde = ym.atDay(1);
        var hasta = ym.atEndOfMonth();

        Map<Integer, Tercero> mapaTerceros = new HashMap<>();
        terceros.findAll().forEach(t -> mapaTerceros.put(t.getId(), t));
        Map<Integer, CategoriaGasto> mapaCats = new HashMap<>();
        categorias.findAll().forEach(c -> mapaCats.put(c.getId(), c));
        Map<Integer, CuentaDinero> mapaCuentas = new HashMap<>();
        cuentas.findAll().forEach(c -> mapaCuentas.put(c.getId(), c));

        List<Obligacion> gastos = obligaciones.delMes(desde, hasta);
        List<PagoTercero> pagos = pagosTercero.delMes(desde, hasta);
        List<MovimientoDinero> movs = movimientos.delMes(desde, hasta);

        Map<Integer, BigDecimal> pagadoPorGasto = new HashMap<>();
        if (!gastos.isEmpty()) {
            for (Object[] f : aplicaciones.aplicadoPorObligacion(gastos.stream().map(Obligacion::getId).toList())) {
                pagadoPorGasto.put((Integer) f[0], (BigDecimal) f[1]);
            }
        }
        Map<Integer, BigDecimal> aplicadoPorPago = new HashMap<>();
        if (!pagos.isEmpty()) {
            for (Object[] f : aplicaciones.aplicadoPorPago(pagos.stream().map(PagoTercero::getId).toList())) {
                aplicadoPorPago.put((Integer) f[0], (BigDecimal) f[1]);
            }
        }

        // ---- soportes: de los gastos del mes y de los egresos (incluye pagos a terceros) del mes
        List<Soporte> docs = new ArrayList<>();
        if (!gastos.isEmpty()) {
            docs.addAll(soportes.findByEntidadTipoAndEntidadIdInOrderByIdAsc(Soporte.OBLIGACION, gastos.stream().map(Obligacion::getId).toList()));
        }
        List<Integer> egresoIds = movs.stream().filter(m -> MovimientoDinero.CLASE_EGRESO.equals(m.getClase())).map(MovimientoDinero::getId).toList();
        if (!egresoIds.isEmpty()) {
            docs.addAll(soportes.findByEntidadTipoAndEntidadIdInOrderByIdAsc(Soporte.MOVIMIENTO, egresoIds));
        }
        docs.sort(Comparator.comparing(Soporte::getId));

        Map<String, List<String>> rutasPorEntidad = new HashMap<>();
        List<List<String>> indice = new ArrayList<>();
        indice.add(fila("soporte_id", "entidad_tipo", "entidad_id", "archivo", "nombre_original", "tipo_mime", "tamano_bytes", "sha256", "estado"));
        List<String> avisos = new ArrayList<>();
        Salida out = new Salida();
        try {
            for (Soporte d : docs) {
                String clave = d.getEntidadTipo() + ":" + d.getEntidadId();
                if (Boolean.TRUE.equals(d.getRetirado())) {
                    indice.add(fila(d.getId(), d.getEntidadTipo(), d.getEntidadId(), "", d.getNombreOriginal(), d.getTipoMime(), d.getTamano(), d.getSha256(), "RETIRADO"));
                    continue;
                }
                String ruta = "soportes/" + d.getEntidadTipo() + "-" + d.getEntidadId() + "/" + d.getId() + "_" + limpiarNombre(d.getNombreOriginal());
                try {
                    var descarga = soporteService.descargar(d.getId());
                    out.agregar(ruta, descarga.contenido());
                    rutasPorEntidad.computeIfAbsent(clave, k -> new ArrayList<>()).add(ruta);
                    indice.add(fila(d.getId(), d.getEntidadTipo(), d.getEntidadId(), ruta, d.getNombreOriginal(), d.getTipoMime(), d.getTamano(), d.getSha256(), "INCLUIDO"));
                } catch (IllegalStateException | jakarta.persistence.EntityNotFoundException e) {
                    avisos.add("Soporte " + d.getId() + " (" + d.getEntidadTipo() + " " + d.getEntidadId() + ") no se pudo incluir: " + e.getMessage());
                    indice.add(fila(d.getId(), d.getEntidadTipo(), d.getEntidadId(), "", d.getNombreOriginal(), d.getTipoMime(), d.getTamano(), d.getSha256(), "NO_DISPONIBLE"));
                }
            }

            // ---- movimientos.csv
            List<List<String>> fm = new ArrayList<>();
            fm.add(fila("movimiento_id", "fecha", "cuenta", "tipo", "clase", "monto", "concepto", "origen_tipo", "origen_id", "tercero_documento",
                    "tercero_nombre", "categoria", "codigo_contable", "referencia", "conciliado", "anulado", "motivo_anulacion", "soportes"));
            Map<Integer, BigDecimal> netoPorCuenta = new LinkedHashMap<>();
            for (MovimientoDinero m : movs) {
                Tercero t = m.getTerceroId() == null ? null : mapaTerceros.get(m.getTerceroId());
                CategoriaGasto c = m.getCategoriaId() == null ? null : mapaCats.get(m.getCategoriaId());
                CuentaDinero cu = mapaCuentas.get(m.getCuentaId());
                fm.add(fila(m.getId(), m.getFecha(), cu == null ? m.getCuentaId() : cu.getNombre(), m.getTipo(), m.getClase(), m.getMonto(), m.getConcepto(),
                        m.getOrigenTipo(), m.getOrigenId(), t == null ? "" : s(t.getNumeroDocumento()), t == null ? "" : t.getNombre(),
                        c == null ? "" : c.getNombre(), c == null ? "" : s(c.getCodigoContable()), m.getReferencia(), sino(m.getConciliadoEn() != null),
                        sino(m.getAnulado()), m.getMotivoAnulacion(), String.join(" | ", rutasPorEntidad.getOrDefault("MOVIMIENTO:" + m.getId(), List.of()))));
                if (!Boolean.TRUE.equals(m.getAnulado())) {
                    BigDecimal signo = MovimientoDinero.INGRESO.equals(m.getTipo()) ? m.getMonto() : m.getMonto().negate();
                    netoPorCuenta.merge(m.getCuentaId(), signo, BigDecimal::add);
                }
            }
            out.agregar("movimientos.csv", CsvUtil.escribir(fm));

            // ---- gastos.csv
            List<List<String>> fg = new ArrayList<>();
            fg.add(fila("gasto_id", "fecha_emision", "fecha_vencimiento", "tercero_documento", "tercero_nombre", "categoria", "codigo_contable", "concepto",
                    "subtotal", "iva", "retenciones", "total", "pagado", "saldo", "tipo_soporte", "numero_soporte", "cufe", "aprobacion", "anulado",
                    "motivo_anulacion", "soportes"));
            for (Obligacion o : gastos) {
                Tercero t = mapaTerceros.get(o.getTerceroId());
                CategoriaGasto c = o.getCategoriaId() == null ? null : mapaCats.get(o.getCategoriaId());
                BigDecimal pagado = pagadoPorGasto.getOrDefault(o.getId(), BigDecimal.ZERO);
                fg.add(fila(o.getId(), o.getFechaEmision(), o.getFechaVencimiento(), t == null ? "" : s(t.getNumeroDocumento()), t == null ? "" : t.getNombre(),
                        c == null ? "" : c.getNombre(), c == null ? "" : s(c.getCodigoContable()), o.getConcepto(), o.getSubtotal(), o.getIva(),
                        o.getRetenciones(), o.getTotal(), pagado, o.getTotal().subtract(pagado), o.getTipoSoporte(), o.getNumeroSoporte(), o.getCufe(),
                        o.getEstadoAprobacion(), sino(o.getAnulada()), o.getMotivoAnulacion(),
                        String.join(" | ", rutasPorEntidad.getOrDefault("OBLIGACION:" + o.getId(), List.of()))));
            }
            out.agregar("gastos.csv", CsvUtil.escribir(fg));

            // ---- pagos_terceros.csv
            List<List<String>> fp = new ArrayList<>();
            fp.add(fila("pago_id", "fecha", "tipo", "tercero_documento", "tercero_nombre", "cuenta", "monto", "aplicado_a_gastos", "referencia",
                    "movimiento_id", "anulado", "motivo_anulacion"));
            for (PagoTercero p : pagos) {
                Tercero t = mapaTerceros.get(p.getTerceroId());
                CuentaDinero cu = mapaCuentas.get(p.getCuentaId());
                fp.add(fila(p.getId(), p.getFecha(), p.getTipo(), t == null ? "" : s(t.getNumeroDocumento()), t == null ? "" : t.getNombre(),
                        cu == null ? p.getCuentaId() : cu.getNombre(), p.getMonto(), aplicadoPorPago.getOrDefault(p.getId(), BigDecimal.ZERO),
                        p.getReferencia(), p.getMovimientoId(), sino(p.getAnulado()), p.getMotivoAnulacion()));
            }
            out.agregar("pagos_terceros.csv", CsvUtil.escribir(fp));

            // ---- terceros.csv (los que aparecen en el mes) y categorias.csv (catalogo completo)
            Set<Integer> usados = new TreeSet<>();
            gastos.forEach(o -> usados.add(o.getTerceroId()));
            pagos.forEach(p -> usados.add(p.getTerceroId()));
            movs.forEach(m -> { if (m.getTerceroId() != null) usados.add(m.getTerceroId()); });
            List<List<String>> ft = new ArrayList<>();
            ft.add(fila("tercero_id", "clase", "tipo_persona", "tipo_documento", "numero_documento", "dv", "nombre", "factura_electronica", "email", "telefono"));
            for (Integer id : usados) {
                Tercero t = mapaTerceros.get(id);
                if (t != null) ft.add(fila(t.getId(), t.getClase(), t.getTipoPersona(), t.getTipoDocumento(), t.getNumeroDocumento(), t.getDv(), t.getNombre(),
                        sino(t.getFactura()), t.getEmail(), t.getTelefono()));
            }
            out.agregar("terceros.csv", CsvUtil.escribir(ft));

            List<List<String>> fc = new ArrayList<>();
            fc.add(fila("categoria_id", "nombre", "categoria_padre", "codigo_contable", "activa"));
            mapaCats.values().stream().sorted(Comparator.comparing(CategoriaGasto::getId)).forEach(c -> {
                CategoriaGasto padre = c.getPadreId() == null ? null : mapaCats.get(c.getPadreId());
                fc.add(fila(c.getId(), c.getNombre(), padre == null ? "" : padre.getNombre(), c.getCodigoContable(), sino(c.getActiva())));
            });
            out.agregar("categorias.csv", CsvUtil.escribir(fc));

            out.agregar("soportes.csv", CsvUtil.escribir(indice));

            // ---- flujo_caja.csv + control de cuadre
            var f = flujo.flujo(ym.toString());
            List<List<String>> ff = new ArrayList<>();
            ff.add(fila("cuenta", "tipo", "saldo_inicial", "cobros", "egresos", "traslados_entrada", "traslados_salida", "saldo_final",
                    "neto_segun_movimientos", "cuadra"));
            boolean todoCuadra = true;
            for (var c : f.cuentas()) {
                BigDecimal neto = netoPorCuenta.getOrDefault(c.cuentaId(), BigDecimal.ZERO);
                boolean cuadra = c.saldoInicial().add(neto).compareTo(c.saldoFinal()) == 0;
                todoCuadra &= cuadra;
                ff.add(fila(c.nombre(), c.tipo(), c.saldoInicial(), c.cobros(), c.egresos(), c.trasladosEntrada(), c.trasladosSalida(), c.saldoFinal(), neto, sino(cuadra)));
            }
            ff.add(fila("TOTAL", "", f.saldoInicial(), f.totalCobros(), f.totalEgresos(), "", "", f.saldoFinal(), "", sino(todoCuadra)));
            out.agregar("flujo_caja.csv", CsvUtil.escribir(ff));
            if (!todoCuadra) avisos.add("Hay cuentas cuyo saldo final no cuadra con los movimientos del mes: revisa flujo_caja.csv");
            if (f.descuadreTraslados().signum() != 0) avisos.add("Los traslados del mes no cuadran (diferencia " + num(f.descuadreTraslados()) + ")");

            long sinSoporte = gastos.stream().filter(o -> !Boolean.TRUE.equals(o.getAnulada()) && Obligacion.SIN_SOPORTE.equals(o.getTipoSoporte())).count();
            long sinArchivo = gastos.stream().filter(o -> !Boolean.TRUE.equals(o.getAnulada()) && !rutasPorEntidad.containsKey("OBLIGACION:" + o.getId())).count();
            LocalDateTime ahora = LocalDateTime.now();
            out.agregar("LEEME.txt", leeme(ym, estado, ahora, gastos.size(), pagos.size(), movs.size(), docs.size(), sinSoporte, sinArchivo, avisos, f.aviso())
                    .getBytes(StandardCharsets.UTF_8));

            List<List<String>> mf = new ArrayList<>();
            mf.add(fila("archivo", "bytes", "sha256"));
            mf.addAll(out.manifiesto);
            ZipEntry e = new ZipEntry("manifiesto.csv");
            e.setTime(0L);
            out.zip.putNextEntry(e);
            out.zip.write(CsvUtil.escribir(mf));
            out.zip.closeEntry();
            out.zip.close();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo armar el paquete");
        }

        String nombre = "paquete-contable-" + ym + "-v" + estado.version() + ".zip";
        byte[] zip = out.bytes.toByteArray();
        auditoria.registrarEvento("paquete_contable", Auditoria.AccionEnum.EXPORTE, null, null,
                "{\"periodo\":\"" + ym + "\",\"version\":" + estado.version() + ",\"bytes\":" + zip.length + ",\"archivos\":" + out.manifiesto.size() + "}");
        return new Paquete(nombre, zip);
    }

    private static String leeme(YearMonth ym, PeriodoContableService.PeriodoDTO est, LocalDateTime generado, int gastos, int pagos, int movs, int soportes,
                                long sinSoporte, long sinArchivo, List<String> avisos, String aviso) {
        StringBuilder b = new StringBuilder();
        b.append("PAQUETE PARA EL CONTADOR — ").append(ym).append(" — versión ").append(est.version()).append("\r\n");
        b.append(aviso).append("\r\n\r\n");
        b.append("AVISO: las columnas de los CSV son PROVISIONALES hasta que el contador las valide con su software.\r\n");
        b.append("Formato: UTF-8 con BOM, separador \";\", fechas AAAA-MM-DD, montos en COP sin separador de miles y con punto decimal.\r\n\r\n");
        b.append("Entregado el: ").append(s(est.entregadoEn())).append("\r\n");
        b.append("Generado el: ").append(generado).append("\r\n\r\n");
        b.append("Contenido\r\n");
        b.append("- flujo_caja.csv: saldo inicial, cobros, egresos, traslados y saldo final por cuenta; la última columna comprueba que cuadre con los movimientos.\r\n");
        b.append("- movimientos.csv: ").append(movs).append(" movimientos de dinero del mes (los anulados vienen marcados y no suman al saldo).\r\n");
        b.append("- gastos.csv: ").append(gastos).append(" gastos por fecha de emisión, con IVA, retenciones, pagado y saldo.\r\n");
        b.append("- pagos_terceros.csv: ").append(pagos).append(" pagos y anticipos a terceros.\r\n");
        b.append("- terceros.csv y categorias.csv: catálogos con el código contable que asignó el contador.\r\n");
        b.append("- soportes.csv y carpeta soportes/: ").append(soportes).append(" soportes registrados de gastos y egresos del mes.\r\n");
        b.append("- manifiesto.csv: tamaño y huella SHA-256 de cada archivo del paquete.\r\n\r\n");
        b.append("Avisos\r\n");
        b.append("- Gastos vigentes marcados SIN_SOPORTE: ").append(sinSoporte).append("\r\n");
        b.append("- Gastos vigentes sin archivo adjunto: ").append(sinArchivo).append("\r\n");
        for (String a : avisos) b.append("- ").append(a).append("\r\n");
        return b.toString();
    }
}
