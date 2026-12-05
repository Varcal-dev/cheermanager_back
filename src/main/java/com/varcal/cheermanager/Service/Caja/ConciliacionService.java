package com.varcal.cheermanager.Service.Caja;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Pago;
import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.Service.Importacion.CsvUtil;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Tesoreria.CuentaDineroRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;

/**
 * Conciliacion: marcar lo que NO es efectivo (transferencia, Nequi, tarjeta...) como verificado contra el extracto del
 * banco. Los ingresos por pago se marcan en el pago; los egresos, pagos a terceros, abonos de viaje y traslados, en su
 * movimiento de dinero (1.6). Conciliar no cambia montos ni estados: solo deja constancia de quien verifico y cuando,
 * por eso funciona aunque la caja de ese dia este cerrada.
 */
@Service
public class ConciliacionService {

    public static final int MAX_FILAS_EXTRACTO = 5000;
    public static final int MAX_BYTES_EXTRACTO = 2 * 1024 * 1024;

    public record PagoFila(Integer id, LocalDate fecha, BigDecimal monto, String metodo, String tipo,
            String numeroFactura, String referencia, boolean conciliado, LocalDateTime conciliadoEn) {
    }

    /** Un movimiento de dinero conciliable (egreso, pago a tercero, abono de viaje o traslado) de una cuenta no efectivo. */
    public record MovimientoFila(Integer id, Integer cuentaId, String cuentaNombre, LocalDate fecha, BigDecimal monto,
            String tipo, String concepto, String origenTipo, String referencia, boolean conciliado,
            LocalDateTime conciliadoEn) {
    }

    /**
     * Sugerencia de cruce: con un pago (pagoId) o con un movimiento de dinero (movimientoId, con su concepto y cuenta en
     * detalleMovimiento); valor con el signo del extracto.
     */
    public record Sugerencia(int fila, LocalDate fecha, BigDecimal valor, String descripcion, String referencia,
            Integer pagoId, String criterio, int diasDiferencia, Integer movimientoId, String detalleMovimiento) {
        public Sugerencia(int fila, LocalDate fecha, BigDecimal valor, String descripcion, String referencia,
                Integer pagoId, String criterio, int diasDiferencia) {
            this(fila, fecha, valor, descripcion, referencia, pagoId, criterio, diasDiferencia, null, null);
        }
    }

    public record LineaSinPago(int fila, LocalDate fecha, BigDecimal valor, String descripcion, String referencia) {
    }

    public record InformeExtracto(int lineasLeidas, int lineasIgnoradas, List<String> avisos,
            List<Sugerencia> sugerencias, List<LineaSinPago> lineasSinPago, List<PagoFila> pagosSinLinea,
            List<MovimientoFila> movimientosSinLinea) {
        public InformeExtracto(int lineasLeidas, int lineasIgnoradas, List<String> avisos, List<Sugerencia> sugerencias,
                List<LineaSinPago> lineasSinPago, List<PagoFila> pagosSinLinea) {
            this(lineasLeidas, lineasIgnoradas, avisos, sugerencias, lineasSinPago, pagosSinLinea, List.of());
        }
    }

    private final PagoRepository pagos;
    private final FacturaRepository facturas;
    private final MovimientoDineroRepository movimientos;
    private final CuentaDineroRepository cuentas;

    public ConciliacionService(PagoRepository pagos, FacturaRepository facturas, MovimientoDineroRepository movimientos,
            CuentaDineroRepository cuentas) {
        this.pagos = pagos;
        this.facturas = facturas;
        this.movimientos = movimientos;
        this.cuentas = cuentas;
    }

    /**
     * Antes de leer y guardar un pago se bloquea su factura (mismo bloqueo que registrar, confirmar y anular): si no,
     * un guardado con datos viejos podria revivir un pago recien anulado, o anularse uno recien conciliado. Con
     * varias facturas se bloquean en orden de id para que dos operaciones masivas no se bloqueen entre si. Requiere
     * transaccion READ_COMMITTED, para que lo leido despues del bloqueo sea lo ultimo confirmado.
     */
    private void bloquearFacturasDe(Collection<Integer> pagoIds) {
        SortedSet<Integer> facturaIds = new TreeSet<>();
        for (Integer id : pagoIds) {
            facturaIds.add(pagos.buscarFacturaId(id)
                    .orElseThrow(() -> new RuntimeException("Pago no encontrado con ID: " + id)));
        }
        facturaIds.forEach(facturas::findByIdForUpdate);
    }

    private static PagoFila fila(Pago p) {
        return new PagoFila(p.getId(), p.getFecha(), p.getMonto(), p.getMetodoPago().getMetodo(),
                p.getTipoPago().getTipo(), p.getFactura().getNumeroFactura(), p.getReferencia(),
                p.getConciliadoEn() != null, p.getConciliadoEn());
    }

    private static void validarRango(LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null) {
            throw new RuntimeException("Indica el rango de fechas (desde y hasta)");
        }
        if (desde.isAfter(hasta)) {
            throw new RuntimeException("La fecha 'desde' no puede ser posterior a 'hasta'");
        }
        if (desde.plusDays(366).isBefore(hasta)) {
            throw new RuntimeException("El rango no puede pasar de un año");
        }
    }

    /** soloPendientes: true = sin conciliar, false = conciliados, null = todos. */
    @Transactional(readOnly = true)
    public List<PagoFila> listar(LocalDate desde, LocalDate hasta, Boolean conciliado) {
        validarRango(desde, hasta);
        List<PagoFila> out = new ArrayList<>();
        for (Pago p : pagos.findNoEfectivoPagadosEnRango(desde, hasta)) {
            boolean c = p.getConciliadoEn() != null;
            if (conciliado == null || conciliado == c) {
                out.add(fila(p));
            }
        }
        return out;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int marcar(List<Integer> ids, boolean conciliado) {
        if (ids == null || ids.isEmpty()) {
            throw new RuntimeException("Selecciona al menos un pago");
        }
        if (ids.size() > 500) {
            throw new RuntimeException("Maximo 500 pagos por operacion");
        }
        int n = 0;
        Integer usuario = FacturaService.usuarioActualId();
        LocalDateTime ahora = LocalDateTime.now();
        LinkedHashSet<Integer> unicos = new LinkedHashSet<>(ids);
        bloquearFacturasDe(unicos);
        for (Integer id : unicos) {
            Pago p = pagos.findById(id).orElseThrow(() -> new RuntimeException("Pago no encontrado con ID: " + id));
            if (p.getEstado() != EstadoPago.Pagado) {
                throw new RuntimeException("El pago " + id + " no esta en estado Pagado: no se puede conciliar");
            }
            if ("efectivo".equalsIgnoreCase(p.getMetodoPago().getMetodo().trim())) {
                throw new RuntimeException("El pago " + id + " es en efectivo: se verifica en el cierre de caja");
            }
            if (conciliado) {
                if (p.getConciliadoEn() == null) {
                    p.setConciliadoEn(ahora);
                    p.setConciliadoPorUsuarioId(usuario);
                    pagos.save(p);
                    n++;
                }
            } else if (p.getConciliadoEn() != null) {
                p.setConciliadoEn(null);
                p.setConciliadoPorUsuarioId(null);
                pagos.save(p);
                n++;
            }
        }
        return n;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PagoFila actualizarReferencia(Integer id, String referencia) {
        bloquearFacturasDe(List.of(id));
        Pago p = pagos.findById(id).orElseThrow(() -> new RuntimeException("Pago no encontrado con ID: " + id));
        String r = referencia == null ? "" : referencia.trim();
        if (r.length() > 100) {
            throw new RuntimeException("La referencia no puede pasar de 100 caracteres");
        }
        p.setReferencia(r.isEmpty() ? null : r);
        return fila(pagos.save(p));
    }

    // ---------------- Movimientos de dinero (1.6) ----------------

    private Map<Integer, CuentaDinero> cuentasPorId() {
        Map<Integer, CuentaDinero> m = new HashMap<>();
        cuentas.findAll().forEach(c -> m.put(c.getId(), c));
        return m;
    }

    private static MovimientoFila filaMov(MovimientoDinero m, Map<Integer, CuentaDinero> cs) {
        CuentaDinero c = cs.get(m.getCuentaId());
        return new MovimientoFila(m.getId(), m.getCuentaId(), c == null ? null : c.getNombre(), m.getFecha(), m.getMonto(),
                m.getTipo(), m.getConcepto(), m.getOrigenTipo(), m.getReferencia(), m.getConciliadoEn() != null,
                m.getConciliadoEn());
    }

    /** Movimientos conciliables del rango. conciliado: true = conciliados, false = pendientes, null = todos. */
    @Transactional(readOnly = true)
    public List<MovimientoFila> listarMovimientos(LocalDate desde, LocalDate hasta, Boolean conciliado) {
        validarRango(desde, hasta);
        Map<Integer, CuentaDinero> cs = cuentasPorId();
        List<MovimientoFila> out = new ArrayList<>();
        for (MovimientoDinero m : movimientos.conciliablesEnRango(desde, hasta)) {
            if (conciliado == null || conciliado == (m.getConciliadoEn() != null)) {
                out.add(filaMov(m, cs));
            }
        }
        return out;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int marcarMovimientos(List<Integer> ids, boolean conciliado) {
        if (ids == null || ids.isEmpty()) {
            throw new RuntimeException("Selecciona al menos un movimiento");
        }
        if (ids.size() > 500) {
            throw new RuntimeException("Maximo 500 movimientos por operacion");
        }
        Map<Integer, CuentaDinero> cs = cuentasPorId();
        Integer usuario = FacturaService.usuarioActualId();
        LocalDateTime ahora = LocalDateTime.now();
        int n = 0;
        for (Integer id : new TreeSet<>(ids)) { // en orden de id: dos operaciones masivas no se bloquean entre si
            MovimientoDinero m = movimientos.findByIdForUpdate(id)
                    .orElseThrow(() -> new RuntimeException("Movimiento no encontrado con ID: " + id));
            if (Boolean.TRUE.equals(m.getAnulado())) {
                throw new RuntimeException("El movimiento " + id + " esta anulado: no se puede conciliar");
            }
            if (MovimientoDinero.ORIGEN_PAGO.equals(m.getOrigenTipo())) {
                throw new RuntimeException("El movimiento " + id + " es el cobro de un pago: se concilia desde el pago");
            }
            CuentaDinero c = cs.get(m.getCuentaId());
            if (c == null || CuentaDinero.EFECTIVO.equals(c.getTipo())) {
                throw new RuntimeException("El movimiento " + id + " es de una cuenta en efectivo: se verifica en el cierre de caja");
            }
            if (conciliado) {
                if (m.getConciliadoEn() == null) {
                    m.setConciliadoEn(ahora);
                    m.setConciliadoPor(usuario);
                    movimientos.save(m);
                    n++;
                }
            } else if (m.getConciliadoEn() != null) {
                m.setConciliadoEn(null);
                m.setConciliadoPor(null);
                movimientos.save(m);
                n++;
            }
        }
        return n;
    }

    /**
     * Lee el extracto y sugiere cruces. No guarda nada: el usuario confirma despues con marcar() o marcarMovimientos().
     * Lineas positivas: primero contra pagos, lo que sobre contra entradas de traslado y abonos de viaje. Lineas
     * negativas: contra egresos, pagos a terceros y salidas de traslado.
     */
    @Transactional(readOnly = true)
    public InformeExtracto analizarExtracto(byte[] csv, int ventanaDias) {
        if (csv == null || csv.length == 0) {
            throw new RuntimeException("El archivo esta vacio");
        }
        if (csv.length > MAX_BYTES_EXTRACTO) {
            throw new RuntimeException("El archivo pesa mas de 2 MB");
        }
        int ventana = Math.max(0, Math.min(ventanaDias, 10));
        List<String[]> filas = CsvUtil.leer(csv);
        if (filas.isEmpty()) {
            throw new RuntimeException("El archivo no tiene filas");
        }
        Map<String, Integer> col = new HashMap<>();
        String[] enc = filas.get(0);
        for (int i = 0; i < enc.length; i++) {
            col.putIfAbsent(ExtractoParseo.nombreColumna(enc[i]), i);
        }
        if (!col.containsKey("fecha") || !col.containsKey("valor")) {
            throw new RuntimeException("El extracto debe tener al menos las columnas 'fecha' y 'valor' "
                    + "(tambien se leen 'descripcion' y 'referencia')");
        }
        if (filas.size() - 1 > MAX_FILAS_EXTRACTO) {
            throw new RuntimeException("El extracto tiene mas de " + MAX_FILAS_EXTRACTO + " filas: dividelo por periodos");
        }
        List<String> avisos = new ArrayList<>();
        List<ConciliacionMatcher.Linea> positivas = new ArrayList<>();
        List<ConciliacionMatcher.Linea> negativas = new ArrayList<>();
        Map<Integer, String[]> textos = new HashMap<>(); // indice -> {descripcion, referencia}
        Map<Integer, Integer> signos = new HashMap<>();
        int ignoradas = 0;
        for (int i = 1; i < filas.size(); i++) {
            String[] f = filas.get(i);
            int numero = i + 1; // numero de fila tal como la ve la persona en la hoja
            if (vacia(f)) {
                continue;
            }
            try {
                LocalDate fecha = ExtractoParseo.fecha(celda(f, col.get("fecha")));
                BigDecimal valor = ExtractoParseo.monto(celda(f, col.get("valor")));
                if (valor.signum() == 0) {
                    ignoradas++; // filas en cero
                    continue;
                }
                String desc = celda(f, col.get("descripcion"));
                String ref = celda(f, col.get("referencia"));
                // El cruce usa el valor absoluto; el signo (entrada o salida) decide contra que se busca.
                (valor.signum() > 0 ? positivas : negativas)
                        .add(new ConciliacionMatcher.Linea(numero, fecha, valor.abs(), ref));
                textos.put(numero, new String[] { desc, ref });
                signos.put(numero, valor.signum());
            } catch (IllegalArgumentException e) {
                ignoradas++;
                if (avisos.size() < 20) {
                    avisos.add("Fila " + numero + ": " + ErrorPublico.de(e) + " (se omitio)");
                }
            }
        }
        int leidas = positivas.size() + negativas.size();
        if (leidas == 0) {
            return new InformeExtracto(0, ignoradas, avisos, List.of(), List.of(), List.of());
        }
        List<ConciliacionMatcher.Linea> todas = new ArrayList<>(positivas);
        todas.addAll(negativas);
        LocalDate min = todas.stream().map(ConciliacionMatcher.Linea::fecha).min(LocalDate::compareTo).get();
        LocalDate max = todas.stream().map(ConciliacionMatcher.Linea::fecha).max(LocalDate::compareTo).get();
        Map<Integer, ConciliacionMatcher.Linea> porLinea = new HashMap<>();
        todas.forEach(l -> porLinea.put(l.indice(), l));

        List<Sugerencia> sugerencias = new ArrayList<>();
        List<Integer> sinCruce = new ArrayList<>();
        List<PagoFila> sinLinea = new ArrayList<>();

        // --- Entradas: pagos sin conciliar (se amplia el rango por la ventana de dias)
        List<ConciliacionMatcher.Linea> restantes = positivas;
        if (!positivas.isEmpty()) {
            LocalDate pMin = positivas.stream().map(ConciliacionMatcher.Linea::fecha).min(LocalDate::compareTo).get();
            LocalDate pMax = positivas.stream().map(ConciliacionMatcher.Linea::fecha).max(LocalDate::compareTo).get();
            Map<Integer, Pago> porId = new HashMap<>();
            List<ConciliacionMatcher.Candidato> candidatos = new ArrayList<>();
            for (Pago p : pagos.findNoEfectivoPagadosEnRango(pMin.minusDays(ventana), pMax.plusDays(ventana))) {
                if (p.getConciliadoEn() == null) {
                    porId.put(p.getId(), p);
                    candidatos.add(new ConciliacionMatcher.Candidato(p.getId(), p.getFecha(), p.getMonto(), p.getReferencia()));
                }
            }
            ConciliacionMatcher.Resultado r = ConciliacionMatcher.cruzar(positivas, candidatos, ventana);
            for (ConciliacionMatcher.Coincidencia c : r.coincidencias()) {
                sugerencias.add(sugerencia(porLinea.get(c.indiceLinea()), textos, 1, c, true, null));
            }
            r.pagosSinLinea().forEach(id -> sinLinea.add(fila(porId.get(id))));
            Set<Integer> sin = new java.util.HashSet<>(r.lineasSinPago());
            restantes = positivas.stream().filter(l -> sin.contains(l.indice())).toList();
        }

        // --- Movimientos de dinero sin conciliar, de cuentas no efectivo
        Map<Integer, CuentaDinero> cs = cuentasPorId();
        List<MovimientoDinero> movs = movimientos.conciliablesEnRango(min.minusDays(ventana), max.plusDays(ventana))
                .stream().filter(m -> m.getConciliadoEn() == null).toList();
        Map<Integer, MovimientoDinero> movPorId = new HashMap<>();
        movs.forEach(m -> movPorId.put(m.getId(), m));
        List<MovimientoFila> movSinLinea = new ArrayList<>();
        sinCruce.addAll(cruzarMovimientos(restantes, positivas, MovimientoDinero.INGRESO, movs, ventana, textos, porLinea,
                sugerencias, movSinLinea, cs));
        sinCruce.addAll(cruzarMovimientos(negativas, negativas, MovimientoDinero.EGRESO, movs, ventana, textos, porLinea,
                sugerencias, movSinLinea, cs));

        sugerencias.sort((a, b) -> Integer.compare(a.fila(), b.fila()));
        sinCruce.sort(Integer::compare);
        List<LineaSinPago> sinPago = new ArrayList<>();
        for (Integer idx : sinCruce) {
            ConciliacionMatcher.Linea l = porLinea.get(idx);
            String[] t = textos.get(idx);
            sinPago.add(new LineaSinPago(idx, l.fecha(), BigDecimal.valueOf(signos.get(idx)).multiply(l.monto()), t[0], t[1]));
        }
        return new InformeExtracto(leidas, ignoradas, avisos, sugerencias, sinPago, sinLinea, movSinLinea);
    }

    /**
     * Cruza {@code lineas} (las que aun no tienen pareja) con los movimientos del tipo dado. Devuelve las filas que
     * siguen sin pareja y agrega a movSinLinea los movimientos sin pareja que caen dentro del periodo de {@code todas}
     * (todas las lineas de ese signo).
     */
    private List<Integer> cruzarMovimientos(List<ConciliacionMatcher.Linea> lineas, List<ConciliacionMatcher.Linea> todas,
            String tipo, List<MovimientoDinero> movs, int ventana, Map<Integer, String[]> textos,
            Map<Integer, ConciliacionMatcher.Linea> porLinea, List<Sugerencia> sugerencias,
            List<MovimientoFila> movSinLinea, Map<Integer, CuentaDinero> cs) {
        if (todas.isEmpty()) {
            return List.of();
        }
        List<ConciliacionMatcher.Candidato> cand = new ArrayList<>();
        for (MovimientoDinero m : movs) {
            if (tipo.equals(m.getTipo())) {
                cand.add(new ConciliacionMatcher.Candidato(m.getId(), m.getFecha(), m.getMonto(), m.getReferencia()));
            }
        }
        List<Integer> sin = new ArrayList<>();
        Set<Integer> usados = new java.util.HashSet<>();
        if (lineas.isEmpty()) {
            // todas las lineas de este signo ya cruzaron con pagos: los movimientos del periodo quedan sin pareja
        } else {
            ConciliacionMatcher.Resultado r = ConciliacionMatcher.cruzar(lineas, cand, ventana);
            for (ConciliacionMatcher.Coincidencia c : r.coincidencias()) {
                MovimientoDinero m = movs.stream().filter(x -> x.getId() == c.pagoId()).findFirst().orElseThrow();
                CuentaDinero cu = cs.get(m.getCuentaId());
                String detalle = m.getConcepto() + (cu == null ? "" : " · " + cu.getNombre());
                sugerencias.add(sugerencia(porLinea.get(c.indiceLinea()), textos, tipo.equals(MovimientoDinero.EGRESO) ? -1 : 1, c, false, detalle));
                usados.add(c.pagoId());
            }
            sin.addAll(r.lineasSinPago());
        }
        LocalDate mn = todas.stream().map(ConciliacionMatcher.Linea::fecha).min(LocalDate::compareTo).get();
        LocalDate mx = todas.stream().map(ConciliacionMatcher.Linea::fecha).max(LocalDate::compareTo).get();
        for (ConciliacionMatcher.Candidato c : cand) {
            if (!usados.contains(c.pagoId()) && !c.fecha().isBefore(mn) && !c.fecha().isAfter(mx)) {
                movs.stream().filter(m -> m.getId() == c.pagoId()).findFirst().ifPresent(m -> movSinLinea.add(filaMov(m, cs)));
            }
        }
        return sin;
    }

    private static Sugerencia sugerencia(ConciliacionMatcher.Linea l, Map<Integer, String[]> textos, int signo,
            ConciliacionMatcher.Coincidencia c, boolean conPago, String detalle) {
        String[] t = textos.get(l.indice());
        BigDecimal valor = signo < 0 ? l.monto().negate() : l.monto();
        return new Sugerencia(l.indice(), l.fecha(), valor, t[0], t[1], conPago ? c.pagoId() : null, c.criterio(),
                c.diasDiferencia(), conPago ? null : c.pagoId(), conPago ? null : detalle);
    }

    private static boolean vacia(String[] f) {
        for (String s : f) {
            if (s != null && !s.isBlank()) {
                return false;
            }
        }
        return true;
    }

    private static String celda(String[] f, Integer i) {
        if (i == null || i >= f.length || f[i] == null) {
            return "";
        }
        return f[i].trim();
    }
}
