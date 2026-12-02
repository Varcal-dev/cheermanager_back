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
import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;
import com.varcal.cheermanager.Models.Tesoreria.MetodoPagoCuenta;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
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

    public static final String CAJA_GENERAL = "Caja general";
    public static final String BANCO_PRINCIPAL = "Banco principal";
    private static final Set<String> TIPOS = Set.of(CuentaDinero.EFECTIVO, CuentaDinero.BANCO, CuentaDinero.OTRO);

    public record CuentaDTO(Integer id, String nombre, String tipo, BigDecimal saldoInicial, boolean activa,
                            BigDecimal saldo) {
    }

    public record CuentaRequest(String nombre, String tipo, BigDecimal saldoInicial, Boolean activa) {
    }

    public record MapeoDTO(Integer metodoPagoId, String metodo, Integer cuentaId, String cuentaNombre) {
    }

    public record MovimientoDTO(Integer id, Integer cuentaId, String cuentaNombre, String tipo, BigDecimal monto,
                                LocalDate fecha, String concepto, String origenTipo, Integer origenId,
                                boolean anulado) {
    }

    private final CuentaDineroRepository cuentas;
    private final MetodoPagoCuentaRepository mapeos;
    private final MovimientoDineroRepository movimientos;
    private final MetodoPagoRepository metodos;

    public TesoreriaService(CuentaDineroRepository cuentas, MetodoPagoCuentaRepository mapeos,
                            MovimientoDineroRepository movimientos, MetodoPagoRepository metodos) {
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
                inicial.add(neto == null ? BigDecimal.ZERO : neto));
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
        return cuentas.findAllByOrderByNombreAsc().stream().filter(c -> Boolean.TRUE.equals(c.getActiva()))
                .findFirst().orElse(null);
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
        if (cuenta == null) return null;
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

    /** Anula el movimiento del origen (si existe y sigue vigente). Los cobros anteriores a F1 no tienen movimiento. */
    @Transactional
    public void anularPorOrigen(String origenTipo, Integer origenId) {
        movimientos.findByOrigenTipoAndOrigenId(origenTipo, origenId).ifPresent(m -> {
            if (!Boolean.TRUE.equals(m.getAnulado())) {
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
        return PaginaDTO.de(page, lista -> lista.stream().map(m -> new MovimientoDTO(m.getId(), m.getCuentaId(),
                nombres.get(m.getCuentaId()), m.getTipo(), m.getMonto(), m.getFecha(), m.getConcepto(),
                m.getOrigenTipo(), m.getOrigenId(), Boolean.TRUE.equals(m.getAnulado()))).toList());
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
