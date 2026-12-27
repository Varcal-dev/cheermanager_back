package com.varcal.cheermanager.Service.Tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.Models.Financiero.MetodoPago;
import com.varcal.cheermanager.Models.Gastos.CategoriaGasto;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;
import com.varcal.cheermanager.Models.Tesoreria.MetodoPagoCuenta;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Caja.CajaService;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
import com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Tesoreria.CuentaDineroRepository;
import com.varcal.cheermanager.repository.Tesoreria.MetodoPagoCuentaRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;

/**
 * Tesoreria (F1 1.1): cuentas de dinero del club y libro de movimientos. Cada cobro (pago de factura, abono de viaje)
 * genera UN movimiento de ingreso en la cuenta que corresponde a su metodo de pago; al anular el cobro, el movimiento
 * se anula. Es un registro de apoyo para el contador: no reemplaza la contabilidad. Todo es por club (TenantId).
 */
@Service
public class TesoreriaService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(TesoreriaService.class);

    public static final String CAJA_GENERAL = "Caja general";
    public static final String BANCO_PRINCIPAL = "Banco principal";
    private static final Set<String> TIPOS = Set.of(CuentaDinero.EFECTIVO, CuentaDinero.BANCO, CuentaDinero.OTRO);

    public record CuentaDTO(Integer id, String nombre, String tipo, BigDecimal saldoInicial, boolean activa,
                            BigDecimal saldo, LocalDate fechaCorte) {
    }

    public record CuentaRequest(String nombre, String tipo, BigDecimal saldoInicial, Boolean activa,
                                LocalDate fechaCorte) {
        public CuentaRequest(String nombre, String tipo, BigDecimal saldoInicial, Boolean activa) {
            this(nombre, tipo, saldoInicial, activa, null);
        }
    }

    public record EgresoRequest(Integer cuentaId, BigDecimal monto, LocalDate fecha, String concepto,
                                String referencia, Integer terceroId, Integer categoriaId) {
        public EgresoRequest(Integer cuentaId, BigDecimal monto, LocalDate fecha, String concepto, String referencia) {
            this(cuentaId, monto, fecha, concepto, referencia, null, null);
        }
    }

    public record TrasladoRequest(Integer cuentaOrigenId, Integer cuentaDestinoId, BigDecimal monto, LocalDate fecha,
                                  String concepto) {
    }

    /** Lo que quedo registrado/anulado y un aviso (p. ej. saldo negativo) que la pantalla muestra. */
    public record Resultado(List<MovimientoDTO> movimientos, String aviso) {
    }

    public record MapeoDTO(Integer metodoPagoId, String metodo, Integer cuentaId, String cuentaNombre) {
    }

    public record MovimientoDTO(Integer id, Integer cuentaId, String cuentaNombre, String tipo, BigDecimal monto,
                                LocalDate fecha, String concepto, String origenTipo, Integer origenId,
                                boolean anulado, String clase, String referencia, String motivoAnulacion,
                                Integer enlaceId, Integer terceroId, String terceroNombre, Integer categoriaId,
                                String categoriaNombre) {
    }

    private final CuentaDineroRepository cuentas;
    private final MetodoPagoCuentaRepository mapeos;
    private final MovimientoDineroRepository movimientos;
    private final MetodoPagoRepository metodos;
    private final CajaService caja;
    private final TerceroRepository terceros;
    private final CategoriaGastoRepository categorias;

    private final com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService periodos;

    public TesoreriaService(CuentaDineroRepository cuentas, MetodoPagoCuentaRepository mapeos,
                            MovimientoDineroRepository movimientos, MetodoPagoRepository metodos, CajaService caja,
                            TerceroRepository terceros, CategoriaGastoRepository categorias,
                            com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService periodos) {
        this.periodos = periodos;
        this.caja = caja;
        this.terceros = terceros;
        this.categorias = categorias;
        this.cuentas = cuentas;
        this.mapeos = mapeos;
        this.movimientos = movimientos;
        this.metodos = metodos;
    }

    // ---------------- Cuentas ----------------

    @Transactional(readOnly = true)
    public List<CuentaDTO> listarCuentas() {
        Map<Integer, BigDecimal> neto = new HashMap<>();
        for (Object[] fila : movimientos.netoPorCuenta()) {
            neto.put((Integer) fila[0], (BigDecimal) fila[1]);
        }
        return cuentas.findAllByOrderByNombreAsc().stream().map(c -> aDto(c, neto.get(c.getId()))).toList();
    }

    private static CuentaDTO aDto(CuentaDinero c, BigDecimal neto) {
        BigDecimal inicial = c.getSaldoInicial() == null ? BigDecimal.ZERO : c.getSaldoInicial();
        return new CuentaDTO(c.getId(), c.getNombre(), c.getTipo(), inicial, Boolean.TRUE.equals(c.getActiva()),
                inicial.add(neto == null ? BigDecimal.ZERO : neto), c.getFechaCorte());
    }

    @Transactional
    public CuentaDTO crearCuenta(CuentaRequest req) {
        CuentaDinero c = new CuentaDinero();
        aplicar(c, req, true);
        c.setCreadaEn(LocalDateTime.now());
        return aDto(cuentas.save(c), BigDecimal.ZERO);
    }

    @Transactional
    public CuentaDTO actualizarCuenta(Integer id, CuentaRequest req) {
        CuentaDinero c = cuentas.findById(id).orElseThrow(() -> new IllegalArgumentException("Cuenta no encontrada"));
        boolean desactiva = req.activa() != null && !req.activa() && Boolean.TRUE.equals(c.getActiva());
        if (desactiva && !mapeos.findByCuentaId(id).isEmpty()) {
            throw new IllegalArgumentException("La cuenta «" + c.getNombre() + "» recibe el dinero de uno o más "
                    + "métodos de pago. Asigna esos métodos a otra cuenta antes de desactivarla.");
        }
        if (req != null && movimientos.existsByCuentaId(id)) {
            // Cambiar tipo, saldo inicial o fecha de corte con movimientos reescribe el pasado (saldos, caja y conciliacion).
            BigDecimal nuevoInicial = req.saldoInicial() == null ? BigDecimal.ZERO : req.saldoInicial();
            BigDecimal actual = c.getSaldoInicial() == null ? BigDecimal.ZERO : c.getSaldoInicial();
            String nuevoTipo = req.tipo() == null ? "" : req.tipo().trim().toUpperCase();
            if (!nuevoTipo.equals(c.getTipo()) || nuevoInicial.compareTo(actual) != 0
                    || !java.util.Objects.equals(req.fechaCorte(), c.getFechaCorte())) {
                throw new IllegalArgumentException("La cuenta «" + c.getNombre() + "» ya tiene movimientos: no se puede cambiar "
                        + "su tipo, saldo inicial ni fecha de corte. Crea otra cuenta o registra un ajuste.");
            }
        }
        aplicar(c, req, false);
        cuentas.save(c);
        return listarCuentas().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    private void aplicar(CuentaDinero c, CuentaRequest req, boolean nueva) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos de la cuenta");
        String nombre = req.nombre() == null ? "" : req.nombre().trim();
        if (nombre.isEmpty() || nombre.length() > 80) {
            throw new IllegalArgumentException("El nombre de la cuenta es obligatorio (máximo 80 caracteres)");
        }
        var igual = cuentas.findByNombreIgnoreCase(nombre);
        if (igual.isPresent() && !igual.get().getId().equals(c.getId())) {
            throw new IllegalArgumentException("Ya existe una cuenta con ese nombre");
        }
        String tipo = req.tipo() == null ? "" : req.tipo().trim().toUpperCase();
        if (!TIPOS.contains(tipo)) {
            throw new IllegalArgumentException("Tipo de cuenta no válido (EFECTIVO, BANCO u OTRO)");
        }
        BigDecimal inicial = req.saldoInicial() == null ? BigDecimal.ZERO : req.saldoInicial();
        if (inicial.signum() < 0 || inicial.scale() > 2 || inicial.precision() - inicial.scale() > 12) {
            throw new IllegalArgumentException("El saldo inicial debe ser un valor positivo con máximo 2 decimales");
        }
        c.setNombre(nombre);
        c.setTipo(tipo);
        c.setSaldoInicial(inicial);
        c.setFechaCorte(req.fechaCorte());
        if (nueva) {
            c.setActiva(req.activa() == null || req.activa());
        } else if (req.activa() != null) {
            c.setActiva(req.activa());
        }
    }

    // ---------------- Metodo de pago -> cuenta ----------------

    @Transactional(readOnly = true)
    public List<MapeoDTO> listarMapeos() {
        Map<Integer, CuentaDinero> porId = new HashMap<>();
        cuentas.findAll().forEach(c -> porId.put(c.getId(), c));
        Map<Integer, Integer> cuentaDe = new HashMap<>();
        mapeos.findAll().forEach(m -> cuentaDe.put(m.getMetodoPagoId(), m.getCuentaId()));
        return metodos.findAll().stream().map(m -> {
            Integer cuentaId = cuentaDe.get(m.getId());
            CuentaDinero c = cuentaId == null ? null : porId.get(cuentaId);
            return new MapeoDTO(m.getId(), m.getMetodo(), c == null ? null : c.getId(),
                    c == null ? null : c.getNombre());
        }).toList();
    }

    @Transactional
    public MapeoDTO asignarMapeo(Integer metodoPagoId, Integer cuentaId) {
        if (metodoPagoId == null || cuentaId == null) {
            throw new IllegalArgumentException("Indica el método de pago y la cuenta");
        }
        MetodoPago metodo = metodos.findById(metodoPagoId)
                .orElseThrow(() -> new IllegalArgumentException("Método de pago no encontrado"));
        CuentaDinero cuenta = cuentas.findById(cuentaId)
                .orElseThrow(() -> new IllegalArgumentException("Cuenta no encontrada"));
        if (!Boolean.TRUE.equals(cuenta.getActiva())) {
            throw new IllegalArgumentException("La cuenta «" + cuenta.getNombre() + "» está desactivada");
        }
        MetodoPagoCuenta m = mapeos.findByMetodoPagoId(metodoPagoId).orElseGet(MetodoPagoCuenta::new);
        m.setMetodoPagoId(metodoPagoId);
        m.setCuentaId(cuentaId);
        mapeos.save(m);
        return new MapeoDTO(metodo.getId(), metodo.getMetodo(), cuenta.getId(), cuenta.getNombre());
    }

    /** Valida que el metodo de pago exista (los cobros sin metodo no pueden asignarse a una cuenta). */
    public void exigirMetodoPago(Integer metodoPagoId) {
        if (metodoPagoId == null || !metodos.existsById(metodoPagoId)) {
            throw new IllegalArgumentException("Indica el método de pago del abono");
        }
    }

    /** Cuenta donde entra un metodo de pago: la mapeada; si no hay, la primera cuenta activa; null si no hay cuentas. */
    private CuentaDinero cuentaDestino(Integer metodoPagoId) {
        if (metodoPagoId != null) {
            var mapeo = mapeos.findByMetodoPagoId(metodoPagoId);
            if (mapeo.isPresent()) {
                var cuenta = cuentas.findById(mapeo.get().getCuentaId());
                if (cuenta.isPresent() && Boolean.TRUE.equals(cuenta.get().getActiva())) return cuenta.get();
            }
        }
        // Sin mapeo: la cuenta por defecto segun el metodo (Efectivo -> una cuenta de efectivo; los demas -> una que no lo sea),
        // la misma regla con la que se siembran los clubes nuevos. Solo si no hay de ese tipo, la primera activa.
        List<CuentaDinero> activas = cuentas.findAllByOrderByNombreAsc().stream()
                .filter(c -> Boolean.TRUE.equals(c.getActiva())).toList();
        boolean efectivo = metodoPagoId != null && metodos.findById(metodoPagoId)
                .map(m -> "Efectivo".equalsIgnoreCase(m.getMetodo())).orElse(false);
        CuentaDinero porTipo = activas.stream()
                .filter(c -> efectivo == CuentaDinero.EFECTIVO.equals(c.getTipo())).findFirst().orElse(null);
        if (porTipo != null) return porTipo;
        if (!activas.isEmpty()) {
            log.warn("Tesoreria: el metodo de pago {} no tiene cuenta asignada ni cuenta por defecto de su tipo; "
                    + "se usa {}. Asignalo en Tesoreria > Metodos de pago", metodoPagoId, activas.get(0).getNombre());
            return activas.get(0);
        }
        return null;
    }

    // ---------------- Movimientos ----------------

    /**
     * Registra el ingreso de un cobro. Idempotente por (origen, id): si ya existe devuelve el existente. Si el club
     * no tiene ninguna cuenta activa no se registra nada (no se frena el cobro por esto). Corre en la transaccion
     * de quien llama, para que cobro y movimiento se guarden juntos o ninguno.
     */
    @Transactional
    public MovimientoDinero registrarIngreso(String origenTipo, Integer origenId, Integer metodoPagoId,
                                             BigDecimal monto, LocalDate fecha, String concepto) {
        var previo = movimientos.findByOrigenTipoAndOrigenId(origenTipo, origenId);
        if (previo.isPresent()) return previo.get();
        if (monto == null || monto.signum() <= 0) return null;
        CuentaDinero cuenta = cuentaDestino(metodoPagoId);
        if (cuenta == null) {
            // El cobro no se frena, pero que no se pierda en silencio: queda en el log para que el club cree una cuenta.
            log.warn("Tesoreria: cobro {}#{} por {} sin cuenta activa donde registrarlo (no entra a tesoreria)", origenTipo, origenId, monto);
            return null;
        }
        // Todo ingreso automatico (pagos, abonos de viaje...) respeta el mes entregado y el cierre de caja.
        periodos.exigirAbierto(fecha);
        exigirDiaAbierto(fecha, cuenta);
        MovimientoDinero mov = new MovimientoDinero();
        mov.setCuentaId(cuenta.getId());
        mov.setTipo(MovimientoDinero.INGRESO);
        mov.setMonto(monto);
        mov.setFecha(fecha);
        String c = concepto == null ? "" : concepto.trim();
        mov.setConcepto(c.length() > 200 ? c.substring(0, 200) : c);
        mov.setOrigenTipo(origenTipo);
        mov.setOrigenId(origenId);
        mov.setUsuarioId(FacturaService.usuarioActualId());
        mov.setCreadoEn(LocalDateTime.now());
        return movimientos.save(mov);
    }

    /** Un movimiento conciliado con el extracto no se anula: primero se quita la conciliacion (1.6). */
    static void exigirNoConciliado(MovimientoDinero m) {
        if (m.getConciliadoEn() != null) {
            throw new IllegalArgumentException("El movimiento «" + m.getConcepto() + "» ya está conciliado con el extracto. "
                    + "Quita la conciliación en la pantalla Conciliación y vuelve a intentarlo");
        }
    }

    /** Anula el movimiento del origen (si existe y sigue vigente). Los cobros anteriores a F1 no tienen movimiento. */
    @Transactional
    public void anularPorOrigen(String origenTipo, Integer origenId) {
        movimientos.findByOrigenTipoAndOrigenId(origenTipo, origenId).ifPresent(m -> {
            if (!Boolean.TRUE.equals(m.getAnulado())) {
                exigirNoConciliado(m);
                periodos.exigirAbierto(m.getFecha());
                cuentas.findById(m.getCuentaId()).ifPresent(c -> exigirDiaAbierto(m.getFecha(), c));
                m.setAnulado(Boolean.TRUE);
                m.setAnuladoEn(LocalDateTime.now());
                movimientos.save(m);
            }
        });
    }

    @Transactional(readOnly = true)
    public PaginaDTO<MovimientoDTO> listarMovimientos(Integer cuentaId, LocalDate desde, LocalDate hasta,
                                                      int pagina, int tamano) {
        LocalDate d = desde != null ? desde : LocalDate.of(1900, 1, 1);
        LocalDate h = hasta != null ? hasta : LocalDate.of(2999, 12, 31);
        if (d.isAfter(h)) throw new IllegalArgumentException("La fecha 'desde' no puede ser posterior a 'hasta'");
        int size = Math.min(Math.max(tamano, 1), 100);
        var page = movimientos.buscar(cuentaId, d, h, PageRequest.of(Math.max(pagina, 0), size));
        Map<Integer, String> nombres = new HashMap<>();
        cuentas.findAll().forEach(c -> nombres.put(c.getId(), c.getNombre()));
        Map<Integer, String> tc = new HashMap<>();
        Map<Integer, String> cc = new HashMap<>();
        return PaginaDTO.de(page, lista -> lista.stream()
                .map(m -> conNombres(aDto(m, nombres.get(m.getCuentaId())), tc, cc)).toList());
    }

    private static MovimientoDTO aDto(MovimientoDinero m, String cuentaNombre) {
        return new MovimientoDTO(m.getId(), m.getCuentaId(), cuentaNombre, m.getTipo(), m.getMonto(), m.getFecha(),
                m.getConcepto(), m.getOrigenTipo(), m.getOrigenId(), Boolean.TRUE.equals(m.getAnulado()),
                m.getClase(), m.getReferencia(), m.getMotivoAnulacion(), m.getEnlaceId(),
                m.getTerceroId(), null, m.getCategoriaId(), null);
    }

    /** Agrega los nombres de tercero y categoria (consultas por id, filtradas por club). */
    private MovimientoDTO conNombres(MovimientoDTO d, Map<Integer, String> tercerosCache, Map<Integer, String> categoriasCache) {
        String t = d.terceroId() == null ? null : tercerosCache.computeIfAbsent(d.terceroId(),
                id -> terceros.findById(id).map(Tercero::getNombre).orElse(null));
        String c = d.categoriaId() == null ? null : categoriasCache.computeIfAbsent(d.categoriaId(),
                id -> categorias.findById(id).map(CategoriaGasto::getNombre).orElse(null));
        return new MovimientoDTO(d.id(), d.cuentaId(), d.cuentaNombre(), d.tipo(), d.monto(), d.fecha(), d.concepto(),
                d.origenTipo(), d.origenId(), d.anulado(), d.clase(), d.referencia(), d.motivoAnulacion(), d.enlaceId(),
                d.terceroId(), t, d.categoriaId(), c);
    }

    // ---------------- Egresos y traslados (1.2) ----------------

    /** Salida manual de dinero de una cuenta. Permite dejar la cuenta en negativo, avisando. */
    @Transactional
    public Resultado registrarEgreso(EgresoRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del egreso");
        CuentaDinero cuenta = cuentaActiva(req.cuentaId());
        BigDecimal monto = montoValido(req.monto());
        LocalDate fecha = fechaValida(req.fecha(), cuenta);
        periodos.exigirAbierto(fecha);
        String concepto = conceptoValido(req.concepto());
        exigirDiaAbierto(fecha, cuenta);
        MovimientoDinero m = nuevoManual(cuenta, MovimientoDinero.EGRESO, monto, fecha, concepto,
                MovimientoDinero.CLASE_EGRESO, MovimientoDinero.ORIGEN_EGRESO);
        m.setReferencia(recortar(req.referencia(), 100));
        if (req.terceroId() != null) {
            Tercero t = terceros.findById(req.terceroId())
                    .orElseThrow(() -> new IllegalArgumentException("El tercero no existe en este club"));
            if (!Boolean.TRUE.equals(t.getActivo())) throw new IllegalArgumentException("El tercero «" + t.getNombre() + "» está inactivo");
            m.setTerceroId(t.getId());
        }
        if (req.categoriaId() != null) {
            CategoriaGasto c = categorias.findById(req.categoriaId())
                    .orElseThrow(() -> new IllegalArgumentException("La categoría no existe en este club"));
            if (!Boolean.TRUE.equals(c.getActiva())) throw new IllegalArgumentException("La categoría «" + c.getNombre() + "» está inactiva");
            m.setCategoriaId(c.getId());
        }
        m = movimientos.save(m);
        return new Resultado(List.of(conNombres(aDto(m, cuenta.getNombre()), new HashMap<>(), new HashMap<>())),
                avisoSaldoNegativo(cuenta.getId()));
    }

    /** Egreso creado por un pago a tercero y el aviso (p. ej. saldo negativo) que debe ver quien paga. */
    public record EgresoDePago(MovimientoDinero movimiento, String aviso) {
    }

    /**
     * Egreso de un pago a tercero (F1 1.4), en la MISMA transaccion que el pago. El origen (PAGO_TERCERO, id del pago)
     * es unico por club: el mismo pago no puede crear dos movimientos. Se anula con {@link #anularMovimientoDePago}.
     */
    @Transactional
    public EgresoDePago registrarEgresoDePago(Integer cuentaId, BigDecimal monto, LocalDate fecha, String concepto,
                                              Integer pagoId, String referencia, Integer terceroId, Integer categoriaId) {
        CuentaDinero cuenta = cuentaActiva(cuentaId);
        BigDecimal valor = montoValido(monto);
        LocalDate f = fechaValida(fecha, cuenta);
        periodos.exigirAbierto(f);
        String texto = conceptoValido(concepto);
        exigirDiaAbierto(f, cuenta);
        MovimientoDinero m = nuevoManual(cuenta, MovimientoDinero.EGRESO, valor, f, texto,
                MovimientoDinero.CLASE_EGRESO, MovimientoDinero.ORIGEN_PAGO_TERCERO);
        m.setOrigenId(pagoId);
        m.setReferencia(recortar(referencia, 100));
        m.setTerceroId(terceroId);
        m.setCategoriaId(categoriaId);
        m = movimientos.save(m);
        return new EgresoDePago(m, avisoSaldoNegativo(cuenta.getId()));
    }

    /** Anula el movimiento de un pago a tercero (con el dia de caja abierto si es efectivo). */
    @Transactional
    public void anularMovimientoDePago(Integer movimientoId, String motivo) {
        MovimientoDinero mov = movimientoId == null ? null : movimientos.findByIdForUpdate(movimientoId).orElse(null);
        if (mov == null) throw new IllegalArgumentException("El movimiento del pago no existe");
        if (Boolean.TRUE.equals(mov.getAnulado())) return;
        exigirNoConciliado(mov);
        periodos.exigirAbierto(mov.getFecha());
        cuentas.findById(mov.getCuentaId()).ifPresent(c -> exigirDiaAbierto(mov.getFecha(), c));
        mov.setAnulado(Boolean.TRUE);
        mov.setAnuladoEn(LocalDateTime.now());
        mov.setMotivoAnulacion(FacturaService.validarMotivo(motivo));
        mov.setAnuladoPor(FacturaService.usuarioActualId());
        movimientos.save(mov);
    }

    /** Traslado entre dos cuentas del club: dos movimientos enlazados que no cuentan como ingreso ni gasto. */
    @Transactional
    public Resultado registrarTraslado(TrasladoRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del traslado");
        CuentaDinero origen = cuentaActiva(req.cuentaOrigenId());
        CuentaDinero destino = cuentaActiva(req.cuentaDestinoId());
        if (origen.getId().equals(destino.getId())) {
            throw new IllegalArgumentException("La cuenta de origen y la de destino deben ser distintas");
        }
        BigDecimal monto = montoValido(req.monto());
        LocalDate fecha = fechaValida(req.fecha(), origen);
        fechaValida(req.fecha(), destino);
        periodos.exigirAbierto(fecha);
        String concepto = conceptoValido(req.concepto());
        exigirDiaAbierto(fecha, origen);
        exigirDiaAbierto(fecha, destino);
        String texto = concepto.length() > 170 ? concepto.substring(0, 170) : concepto;
        MovimientoDinero sale = movimientos.save(nuevoManual(origen, MovimientoDinero.EGRESO, monto, fecha,
                "Traslado a " + destino.getNombre() + ": " + texto, MovimientoDinero.CLASE_TRASLADO,
                MovimientoDinero.ORIGEN_TRASLADO));
        MovimientoDinero entra = nuevoManual(destino, MovimientoDinero.INGRESO, monto, fecha,
                "Traslado desde " + origen.getNombre() + ": " + texto, MovimientoDinero.CLASE_TRASLADO,
                MovimientoDinero.ORIGEN_TRASLADO);
        entra.setEnlaceId(sale.getId());
        entra = movimientos.save(entra);
        sale.setEnlaceId(entra.getId());
        sale = movimientos.save(sale);
        return new Resultado(List.of(aDto(sale, origen.getNombre()), aDto(entra, destino.getNombre())),
                avisoSaldoNegativo(origen.getId()));
    }

    /**
     * Anula un egreso o un traslado (los dos movimientos), con motivo. Los cobros se anulan desde su pago o abono.
     * Si el movimiento toca una cuenta de efectivo y la caja de ese dia esta cerrada, hay que reabrirla antes.
     */
    @Transactional
    public Resultado anularMovimiento(Integer id, String motivo) {
        String m = FacturaService.validarMotivo(motivo);
        MovimientoDinero mov = id == null ? null : movimientos.findByIdForUpdate(id).orElse(null);
        if (mov == null) throw new IllegalArgumentException("Movimiento no encontrado");
        if (MovimientoDinero.CLASE_COBRO.equals(mov.getClase())) {
            throw new IllegalArgumentException("Un cobro se anula desde su pago o su abono de viaje, no desde aquí");
        }
        if (MovimientoDinero.ORIGEN_PAGO_TERCERO.equals(mov.getOrigenTipo())) {
            throw new IllegalArgumentException("Un pago a tercero se anula desde Gastos, no desde aquí");
        }
        if (Boolean.TRUE.equals(mov.getAnulado())) throw new IllegalArgumentException("El movimiento ya está anulado");
        MovimientoDinero hermano = mov.getEnlaceId() == null ? null : movimientos.findByIdForUpdate(mov.getEnlaceId()).orElse(null);
        Map<Integer, String> nombres = new HashMap<>();
        cuentas.findAll().forEach(c -> nombres.put(c.getId(), c.getNombre()));
        List<MovimientoDinero> patas = new java.util.ArrayList<>();
        patas.add(mov);
        if (hermano != null && !Boolean.TRUE.equals(hermano.getAnulado())) patas.add(hermano);
        for (MovimientoDinero p : patas) {
            exigirNoConciliado(p);
            periodos.exigirAbierto(p.getFecha());
            cuentas.findById(p.getCuentaId()).ifPresent(c -> exigirDiaAbierto(p.getFecha(), c));
        }
        List<MovimientoDTO> salida = new java.util.ArrayList<>();
        for (MovimientoDinero p : patas) {
            p.setAnulado(Boolean.TRUE);
            p.setAnuladoEn(LocalDateTime.now());
            p.setMotivoAnulacion(m);
            p.setAnuladoPor(FacturaService.usuarioActualId());
            movimientos.save(p);
            salida.add(aDto(p, nombres.get(p.getCuentaId())));
        }
        return new Resultado(salida, null);
    }

    private CuentaDinero cuentaActiva(Integer id) {
        if (id == null) throw new IllegalArgumentException("Elige la cuenta");
        CuentaDinero c = cuentas.findById(id).orElseThrow(() -> new IllegalArgumentException("Cuenta no encontrada"));
        if (!Boolean.TRUE.equals(c.getActiva())) {
            throw new IllegalArgumentException("La cuenta «" + c.getNombre() + "» está desactivada");
        }
        return c;
    }

    private static BigDecimal montoValido(BigDecimal monto) {
        if (monto == null || monto.signum() <= 0 || monto.scale() > 2 || monto.precision() - monto.scale() > 12) {
            throw new IllegalArgumentException("El monto debe ser mayor a cero, con máximo 2 decimales");
        }
        return monto;
    }

    private static LocalDate fechaValida(LocalDate fecha, CuentaDinero cuenta) {
        if (fecha == null) throw new IllegalArgumentException("La fecha es obligatoria");
        if (fecha.isAfter(SuscripcionService.hoy())) throw new IllegalArgumentException("La fecha no puede ser futura");
        if (cuenta.getFechaCorte() != null && fecha.isBefore(cuenta.getFechaCorte())) {
            throw new IllegalArgumentException("La cuenta «" + cuenta.getNombre() + "» lleva saldo desde el "
                    + cuenta.getFechaCorte() + ": no admite movimientos anteriores");
        }
        return fecha;
    }

    private static String conceptoValido(String concepto) {
        String c = concepto == null ? "" : concepto.trim();
        if (c.length() < 3 || c.length() > 200) {
            throw new IllegalArgumentException("El concepto es obligatorio (entre 3 y 200 caracteres)");
        }
        return c;
    }

    private static String recortar(String s, int max) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** Una cuenta de efectivo entra al cierre de caja del dia: con el dia cerrado no se toca. */
    private void exigirDiaAbierto(LocalDate fecha, CuentaDinero cuenta) {
        if (CuentaDinero.EFECTIVO.equals(cuenta.getTipo())) caja.exigirDiaAbiertoParaMovimiento(fecha);
    }

    private MovimientoDinero nuevoManual(CuentaDinero cuenta, String tipo, BigDecimal monto, LocalDate fecha,
                                         String concepto, String clase, String origenTipo) {
        MovimientoDinero m = new MovimientoDinero();
        m.setCuentaId(cuenta.getId());
        m.setTipo(tipo);
        m.setMonto(monto);
        m.setFecha(fecha);
        m.setConcepto(concepto.length() > 200 ? concepto.substring(0, 200) : concepto);
        m.setClase(clase);
        m.setOrigenTipo(origenTipo);
        m.setOrigenId(null);
        m.setUsuarioId(FacturaService.usuarioActualId());
        m.setCreadoEn(LocalDateTime.now());
        return m;
    }

    private String avisoSaldoNegativo(Integer cuentaId) {
        return listarCuentas().stream().filter(c -> c.id().equals(cuentaId) && c.saldo().signum() < 0).findFirst()
                .map(c -> "La cuenta «" + c.nombre() + "» queda con saldo negativo (" + c.saldo().toPlainString() + ")")
                .orElse(null);
    }

    // ---------------- Club nuevo ----------------

    /** Cuentas por defecto de un club nuevo: Efectivo -> Caja general; los demas metodos -> Banco principal. */
    @Transactional
    public void sembrarCuentasPorDefecto() {
        CuentaDinero caja = nuevaCuenta(CAJA_GENERAL, CuentaDinero.EFECTIVO);
        CuentaDinero banco = nuevaCuenta(BANCO_PRINCIPAL, CuentaDinero.BANCO);
        for (MetodoPago m : metodos.findAll()) {
            MetodoPagoCuenta mc = new MetodoPagoCuenta();
            mc.setMetodoPagoId(m.getId());
            mc.setCuentaId("Efectivo".equalsIgnoreCase(m.getMetodo()) ? caja.getId() : banco.getId());
            mapeos.save(mc);
        }
    }

    private CuentaDinero nuevaCuenta(String nombre, String tipo) {
        CuentaDinero c = new CuentaDinero();
        c.setNombre(nombre);
        c.setTipo(tipo);
        c.setSaldoInicial(BigDecimal.ZERO);
        c.setActiva(Boolean.TRUE);
        c.setCreadaEn(LocalDateTime.now());
        return cuentas.save(c);
    }
}
