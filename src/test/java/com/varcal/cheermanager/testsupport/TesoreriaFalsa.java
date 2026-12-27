package com.varcal.cheermanager.testsupport;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.varcal.cheermanager.Models.Financiero.MetodoPago;
import com.varcal.cheermanager.Models.Tesoreria.CuentaDinero;
import com.varcal.cheermanager.Models.Tesoreria.MetodoPagoCuenta;
import com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero;
import com.varcal.cheermanager.Service.Tesoreria.TesoreriaService;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
import com.varcal.cheermanager.repository.Tesoreria.CuentaDineroRepository;
import com.varcal.cheermanager.repository.Tesoreria.MetodoPagoCuentaRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/**
 * TesoreriaService REAL sobre repositorios en memoria (un solo club). Metodos: 1 Efectivo, 2 Transferencia bancaria,
 * 3 Tarjeta. Con {@code sembrar = true} ya tiene Caja general (efectivo) y Banco principal con su mapeo.
 */
public final class TesoreriaFalsa {
    public final List<CuentaDinero> cuentas = new ArrayList<>();
    public final List<MetodoPagoCuenta> mapeos = new ArrayList<>();
    public final List<MovimientoDinero> movimientos = new ArrayList<>();
    public final List<MetodoPago> metodos = new ArrayList<>();
    public final List<com.varcal.cheermanager.Models.Gastos.Tercero> terceros = new ArrayList<>();
    public final List<com.varcal.cheermanager.Models.Gastos.CategoriaGasto> categorias = new ArrayList<>();
    public final PeriodosFalsos periodos = new PeriodosFalsos();
    public final TesoreriaService servicio;
    public final CuentaDineroRepository cuentaRepo;
    public final MovimientoDineroRepository movRepo;
    private int seq = 1;

    public TesoreriaFalsa(boolean sembrar) {
        this(sembrar, new MundoFinanciero.CajaFalsa(new java.util.HashSet<>()));
    }

    public TesoreriaFalsa(boolean sembrar, com.varcal.cheermanager.Service.Caja.CajaService caja) {
        for (Object[] m : new Object[][] { { 1, "Efectivo" }, { 2, "Transferencia bancaria" }, { 3, "Tarjeta" } }) {
            MetodoPago mp = new MetodoPago();
            mp.setId((Integer) m[0]);
            mp.setMetodo((String) m[1]);
            metodos.add(mp);
        }
        var cuentaRepo = Fakes.proxy(CuentaDineroRepository.class, new Repo()
                .on("save", a -> { CuentaDinero c = (CuentaDinero) a[0]; if (c.getId() == null) { c.setId(seq++); cuentas.add(c); } return c; })
                .on("findAll", a -> cuentas)
                .on("findById", a -> cuentas.stream().filter(c -> c.getId().equals(a[0])).findFirst())
                .on("findByNombreIgnoreCase", a -> cuentas.stream().filter(c -> c.getNombre().equalsIgnoreCase((String) a[0])).findFirst())
                .on("findAllByOrderByNombreAsc", a -> cuentas.stream().sorted(java.util.Comparator.comparing(CuentaDinero::getNombre)).toList()));
        var mapeoRepo = Fakes.proxy(MetodoPagoCuentaRepository.class, new Repo()
                .on("save", a -> { MetodoPagoCuenta m = (MetodoPagoCuenta) a[0]; if (m.getId() == null) { m.setId(seq++); mapeos.add(m); } return m; })
                .on("findAll", a -> mapeos)
                .on("findByMetodoPagoId", a -> mapeos.stream().filter(m -> m.getMetodoPagoId().equals(a[0])).findFirst())
                .on("findByCuentaId", a -> mapeos.stream().filter(m -> m.getCuentaId().equals(a[0])).toList()));
        var movRepo = Fakes.proxy(MovimientoDineroRepository.class, new Repo()
                .on("save", a -> { MovimientoDinero m = (MovimientoDinero) a[0]; if (m.getId() == null) { m.setId(seq++); movimientos.add(m); } return m; })
                .on("findById", a -> movimientos.stream().filter(m -> m.getId().equals(a[0])).findFirst())
                .on("netoAntesDe", a -> movimientos.stream().filter(m -> !m.getAnulado() && m.getFecha().isBefore((java.time.LocalDate) a[0]))
                        .collect(java.util.stream.Collectors.groupingBy(MovimientoDinero::getCuentaId, java.util.stream.Collectors.reducing(BigDecimal.ZERO,
                                m -> "INGRESO".equals(m.getTipo()) ? m.getMonto() : m.getMonto().negate(), BigDecimal::add)))
                        .entrySet().stream().map(e -> new Object[] { e.getKey(), e.getValue() }).toList())
                .on("delMes", a -> movimientos.stream().filter(m -> !m.getFecha().isBefore((java.time.LocalDate) a[0])
                        && !m.getFecha().isAfter((java.time.LocalDate) a[1]))
                        .sorted(java.util.Comparator.comparing(MovimientoDinero::getFecha).thenComparing(MovimientoDinero::getId)).toList())
                .on("totalesPorCuentaClase", a -> enRango(a, false).collect(java.util.stream.Collectors.groupingBy(
                        m -> java.util.List.of(m.getCuentaId(), m.getTipo(), m.getClase()), java.util.stream.Collectors.reducing(BigDecimal.ZERO, MovimientoDinero::getMonto, BigDecimal::add)))
                        .entrySet().stream().map(e -> new Object[] { e.getKey().get(0), e.getKey().get(1), e.getKey().get(2), e.getValue() }).toList())
                .on("egresosPorCategoria", a -> enRango(a, false).filter(m -> "EGRESO".equals(m.getTipo()) && !"TRASLADO".equals(m.getClase()))
                        .collect(java.util.stream.Collectors.groupingBy(m -> java.util.Optional.ofNullable(m.getCategoriaId()), java.util.stream.Collectors.reducing(BigDecimal.ZERO, MovimientoDinero::getMonto, BigDecimal::add)))
                        .entrySet().stream().map(e -> new Object[] { e.getKey().orElse(null), e.getValue() }).toList())
                .on("cobrosPorOrigen", a -> enRango(a, false).filter(m -> "INGRESO".equals(m.getTipo()) && !"TRASLADO".equals(m.getClase()))
                        .collect(java.util.stream.Collectors.groupingBy(MovimientoDinero::getOrigenTipo, java.util.stream.Collectors.reducing(BigDecimal.ZERO, MovimientoDinero::getMonto, BigDecimal::add)))
                        .entrySet().stream().map(e -> new Object[] { e.getKey(), e.getValue() }).toList())
                .on("findByIdForUpdate", a -> movimientos.stream().filter(m -> m.getId().equals(a[0])).findFirst())
                .on("existsByCuentaId", a -> movimientos.stream().anyMatch(m -> m.getCuentaId().equals(a[0])))
                .on("conciliablesEnRango", a -> movimientos.stream().filter(m -> !m.getAnulado() && !"PAGO".equals(m.getOrigenTipo())
                        && !m.getFecha().isBefore((java.time.LocalDate) a[0]) && !m.getFecha().isAfter((java.time.LocalDate) a[1])
                        && cuentas.stream().anyMatch(c -> c.getId().equals(m.getCuentaId()) && !"EFECTIVO".equals(c.getTipo()))).toList())
                .on("findByOrigenTipoAndOrigenId", a -> movimientos.stream()
                        .filter(m -> m.getOrigenTipo().equals(a[0]) && a[1].equals(m.getOrigenId())).findFirst())
                .on("netoPorCuenta", a -> {
                    List<Object[]> filas = new ArrayList<>();
                    for (CuentaDinero c : cuentas) {
                        BigDecimal neto = BigDecimal.ZERO;
                        boolean hay = false;
                        for (MovimientoDinero m : movimientos) {
                            if (!m.getCuentaId().equals(c.getId()) || Boolean.TRUE.equals(m.getAnulado())) continue;
                            hay = true;
                            neto = MovimientoDinero.INGRESO.equals(m.getTipo()) ? neto.add(m.getMonto()) : neto.subtract(m.getMonto());
                        }
                        if (hay) filas.add(new Object[] { c.getId(), neto });
                    }
                    return filas;
                }));
        var metodoRepo = Fakes.proxy(MetodoPagoRepository.class, new Repo()
                .on("findAll", a -> metodos)
                .on("findById", a -> metodos.stream().filter(m -> m.getId().equals(a[0])).findFirst())
                .on("existsById", a -> metodos.stream().anyMatch(m -> m.getId().equals(a[0]))));
        var terceroRepo = Fakes.proxy(com.varcal.cheermanager.repository.Gastos.TerceroRepository.class, new Repo()
                .on("findById", a -> terceros.stream().filter(t -> t.getId().equals(a[0])).findFirst()));
        var categoriaRepo = Fakes.proxy(com.varcal.cheermanager.repository.Gastos.CategoriaGastoRepository.class, new Repo()
                .on("findById", a -> categorias.stream().filter(c -> c.getId().equals(a[0])).findFirst()));
        this.cuentaRepo = cuentaRepo;
        this.movRepo = movRepo;
        servicio = new TesoreriaService(cuentaRepo, mapeoRepo, movRepo, metodoRepo, caja, terceroRepo, categoriaRepo, periodos.servicio);
        if (sembrar) servicio.sembrarCuentasPorDefecto();
    }

    public CuentaDinero cuenta(String nombre) {
        return cuentas.stream().filter(c -> c.getNombre().equals(nombre)).findFirst().orElseThrow();
    }

    public Optional<MovimientoDinero> movimientoDe(String origen, Integer id) {
        return movimientos.stream().filter(m -> m.getOrigenTipo().equals(origen) && id.equals(m.getOrigenId())).findFirst();
    }

    private java.util.stream.Stream<MovimientoDinero> enRango(Object[] a, boolean x) {
        return movimientos.stream().filter(m -> !m.getAnulado() && !m.getFecha().isBefore((java.time.LocalDate) a[0])
                && !m.getFecha().isAfter((java.time.LocalDate) a[1]));
    }
}
