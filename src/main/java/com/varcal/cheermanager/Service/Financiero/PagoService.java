package com.varcal.cheermanager.Service.Financiero;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoResponseDTO;
import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.MetodoPago;
import com.varcal.cheermanager.Models.Financiero.Pago;
import com.varcal.cheermanager.Models.Financiero.TipoPago;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Financiero.TipoPagoRepository;
import com.varcal.cheermanager.Service.Caja.CajaService;

@Service
public class PagoService {

    @Autowired
    private PagoRepository pagoRepository;

    @Autowired
    private FacturaRepository facturaRepository;

    @Autowired
    private TipoPagoRepository tipoPagoRepository;

    @Autowired
    private MetodoPagoRepository metodoPagoRepository;

    // Caja (V15): un dia con cierre CERRADA no admite movimientos de dinero.
    @Autowired
    private CajaService cajaService;

    @Autowired
    private com.varcal.cheermanager.Service.Tesoreria.TesoreriaService tesoreria;

    // @Transactional: lee el saldo actual de la factura y luego guarda el pago.
    // Ambas operaciones deben verse como una unidad para evitar que dos pagos
    // simultáneos sobre la misma factura se cuelen sin validar correctamente
    // el saldo (carrera entre el cálculo y el guardado).
    //
    // READ_COMMITTED (igual que anular y actualizarEstado): tras obtener el lock de la factura, toda lectura ve lo ultimo
    // confirmado. Asi, si dos solicitudes con la misma clave compiten, la segunda ve el pago de la primera.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PagoResponseDTO registrarPago(PagoDTO dto) {
        // Lock pesimista sobre la factura: los pagos de una misma factura se procesan en serie.
        Factura factura = facturaRepository.findByIdForUpdate(dto.getFacturaId())
                .orElseThrow(() -> new RuntimeException("Factura no encontrada con ID: " + dto.getFacturaId()));

        // Idempotencia (F-1): una solicitud repetida devuelve el pago ya creado, sin validar ni registrar de nuevo.
        // Va despues del lock para que dos solicitudes iguales y simultaneas se procesen en serie.
        String clave = dto.getClaveIdempotencia();
        if (clave != null && !clave.isBlank()) {
            Optional<Pago> previo = pagoRepository.findByClaveIdempotencia(clave);
            if (previo.isPresent()) {
                return reutilizarPagoDeLaMismaSolicitud(previo.get(), dto);
            }
        }

        TipoPago tipoPago = tipoPagoRepository.findById(dto.getTipoPagoId())
                .orElseThrow(() -> new RuntimeException("Tipo de pago no encontrado con ID: " + dto.getTipoPagoId()));

        MetodoPago metodoPago = metodoPagoRepository.findById(dto.getMetodoPagoId())
                .orElseThrow(() -> new RuntimeException("Método de pago no encontrado con ID: " + dto.getMetodoPagoId()));

        if (Boolean.TRUE.equals(factura.getAnulada())) {
            throw new RuntimeException("La factura " + factura.getNumeroFactura() + " esta anulada: no admite pagos");
        }

        if (dto.getMonto() == null || dto.getMonto().compareTo(BigDecimal.ZERO) <= 0) {
            throw new RuntimeException("El monto del pago debe ser mayor a cero");
        }
        // Centavos: 100.005 se guarda como 100.01 y el limite del saldo se valida con el mismo valor que se guarda.
        dto.setMonto(dto.getMonto().setScale(2, java.math.RoundingMode.HALF_UP));
        if (dto.getMonto().signum() <= 0) {
            throw new RuntimeException("El monto del pago debe ser mayor a cero");
        }

        EstadoPago estado;
        try {
            estado = EstadoPago.valueOf(dto.getEstado());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new RuntimeException("Estado de pago inválido: " + dto.getEstado()
                    + ". Valores permitidos: Pagado, Pendiente, Vencido");
        }

        // "Anulado" solo se alcanza por anular(): exige motivo y deja trazabilidad.
        if (estado == EstadoPago.Anulado) {
            throw new RuntimeException("Un pago no se registra como Anulado. Registralo y luego anulalo con su motivo.");
        }

        // Si el pago se registra como "Pagado", no permitir que la suma de pagos
        // pagados supere el total de la factura (evita sobrepago por error de digitación).
        if (estado == EstadoPago.Pagado) {
            BigDecimal yaPagado = pagoRepository.sumarMontoPagadoPorFactura(factura.getId());
            BigDecimal nuevoTotalPagado = yaPagado.add(dto.getMonto());
            if (nuevoTotalPagado.compareTo(factura.getTotal()) > 0) {
                BigDecimal disponible = factura.getTotal().subtract(yaPagado);
                throw new RuntimeException(
                        "El pago excede el saldo pendiente de la factura. Saldo disponible: " + disponible);
            }
        }

        if (dto.getFecha() == null) {
            throw new RuntimeException("La fecha del pago es obligatoria");
        }
        if (estado == EstadoPago.Pagado) {
            cajaService.exigirDiaAbierto(dto.getFecha());
        }
        Pago pago = new Pago();
        pago.setRegistradoPorUsuarioId(FacturaService.usuarioActualId());
        pago.setCreadoEn(java.time.LocalDateTime.now());
        pago.setReferencia(recortarReferencia(dto.getReferencia()));
        pago.setFactura(factura);
        pago.setTipoPago(tipoPago);
        pago.setMetodoPago(metodoPago);
        pago.setFecha(dto.getFecha());
        pago.setEstado(estado);
        pago.setMonto(dto.getMonto());
        pago.setClaveIdempotencia(clave == null || clave.isBlank() ? null : clave);

        Pago guardado = pagoRepository.save(pago);
        if (estado == EstadoPago.Pagado) {
            registrarIngresoTesoreria(guardado);
        }
        return toResponseDTO(guardado);
    }

    /** F1 1.1: un pago "Pagado" entra al libro de tesoreria, en la cuenta de su metodo de pago (solo pagos nuevos). */
    private void registrarIngresoTesoreria(Pago pago) {
        tesoreria.registrarIngreso(com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero.ORIGEN_PAGO,
                pago.getId(), pago.getMetodoPago() == null ? null : pago.getMetodoPago().getId(), pago.getMonto(),
                pago.getFecha(), "Pago factura " + pago.getFactura().getNumeroFactura());
    }

    /**
     * La clave ya fue usada: si la solicitud es la misma (misma factura y monto) se devuelve el pago original; si trae
     * otros datos es un error del cliente (reutilizo una clave) y no se registra nada.
     */
    private PagoResponseDTO reutilizarPagoDeLaMismaSolicitud(Pago previo, PagoDTO dto) {
        boolean mismaFactura = previo.getFactura() != null && previo.getFactura().getId().equals(dto.getFacturaId());
        boolean mismoMonto = dto.getMonto() != null
                && previo.getMonto().compareTo(dto.getMonto().setScale(2, java.math.RoundingMode.HALF_UP)) == 0;
        if (!mismaFactura || !mismoMonto) {
            throw new RuntimeException("Esta solicitud ya se registro con otros datos. Recarga la lista de pagos "
                    + "y vuelve a abrir el formulario antes de registrar un pago distinto");
        }
        if (previo.getEstado() == EstadoPago.Anulado) {
            throw new RuntimeException("Esta solicitud ya se registro y luego el pago fue anulado. "
                    + "Abre el formulario de nuevo si quieres registrar otro pago");
        }
        return toResponseDTO(previo);
    }

    public List<PagoResponseDTO> listar() {
        return toResponseDTOs(pagoRepository.findAll());
    }

    private static final Set<String> ESTADOS_FILTRO = Set.of("TODOS", "PAGADO", "PENDIENTE", "VENCIDO", "ANULADO");

    /**
     * Listado paginado para la pantalla de Pagos. Todos los filtros son opcionales: q (numero de factura o nombre de la
     * persona), estado (TODOS|PAGADO|PENDIENTE|VENCIDO|ANULADO) y rango de fecha del pago. Mas recientes primero.
     */
    @Transactional(readOnly = true)
    public PaginaDTO<PagoResponseDTO> listarPagina(String q, String estado, LocalDate desde, LocalDate hasta,
                                                   int pagina, int tamano) {
        String estadoN = (estado == null || estado.isBlank()) ? "TODOS" : estado.trim().toUpperCase();
        if (!ESTADOS_FILTRO.contains(estadoN)) {
            throw new IllegalArgumentException("Estado no valido: " + estado);
        }
        String qN = q == null ? "" : q.trim();
        LocalDate d = desde != null ? desde : LocalDate.of(1900, 1, 1);
        LocalDate h = hasta != null ? hasta : LocalDate.of(2999, 12, 31);
        if (d.isAfter(h)) {
            throw new IllegalArgumentException("La fecha 'desde' no puede ser posterior a 'hasta'");
        }
        int size = Math.min(Math.max(tamano, 1), 100);
        int page = Math.max(pagina, 0);

        var resultado = pagoRepository.buscarPagina(qN, estadoN, d, h, PageRequest.of(page, size));
        return PaginaDTO.de(resultado, this::toResponseDTOs);
    }

    /**
     * Tarjetas de la pantalla de Pagos (no dependen de la pagina ni de los filtros): lo recaudado (pagos en estado
     * Pagado) y el saldo pendiente de las facturas vigentes (total - pagado, solo las que aun deben algo).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> resumen() {
        BigDecimal recaudado = pagoRepository.sumarTotalRecaudado();
        BigDecimal pendiente = facturaRepository.sumarTotalFacturasConSaldo()
                .subtract(pagoRepository.sumarPagadoEnFacturasConSaldo());
        return Map.of("totalRecaudado", recaudado, "totalPendiente", pendiente.max(BigDecimal.ZERO));
    }

    public PagoResponseDTO obtenerPorId(Integer id) {
        Pago pago = pagoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Pago no encontrado con ID: " + id));
        return toResponseDTO(pago);
    }

    public List<PagoResponseDTO> listarPorFactura(Integer facturaId) {
        if (!facturaRepository.existsById(facturaId)) {
            throw new RuntimeException("Factura no encontrada con ID: " + facturaId);
        }
        return toResponseDTOs(pagoRepository.findByFacturaId(facturaId));
    }

    public List<PagoResponseDTO> listarPorPersona(Integer personaId) {
        return toResponseDTOs(pagoRepository.findByPersonaId(personaId));
    }

    // Cambia el estado de un pago que todavia NO es dinero recibido (confirmarlo, o moverlo entre Pendiente y
    // Vencido). Un pago "Pagado" ya no cambia de estado: deshacerlo es anular(), que pide motivo y deja rastro.
    // READ_COMMITTED: ver bloquearFacturaYLeerPago.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PagoResponseDTO actualizarEstado(Integer id, String nuevoEstado) {
        Pago pago = bloquearFacturaYLeerPago(id);

        EstadoPago estado;
        try {
            estado = EstadoPago.valueOf(nuevoEstado);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new RuntimeException("Estado de pago inválido: " + nuevoEstado
                    + ". Valores permitidos: Pagado, Pendiente, Vencido");
        }

        if (estado == EstadoPago.Anulado) {
            throw new RuntimeException("Para anular un pago usa la opcion Anular (pide el motivo).");
        }
        if (pago.getEstado() == EstadoPago.Anulado) {
            throw new RuntimeException("El pago esta anulado y ya no se puede modificar.");
        }
        if (pago.getEstado() == EstadoPago.Pagado && estado != EstadoPago.Pagado) {
            throw new RuntimeException("Un pago confirmado no se puede devolver a " + estado.name()
                    + ". Anulalo (con su motivo) y registralo de nuevo.");
        }
        if (estado == EstadoPago.Pagado) {
            cajaService.exigirDiaAbierto(pago.getFecha());
        }

        // Misma validación de sobrepago si se está marcando como "Pagado" ahora.
        if (estado == EstadoPago.Pagado && pago.getEstado() != EstadoPago.Pagado) {
            BigDecimal yaPagado = pagoRepository.sumarMontoPagadoPorFactura(pago.getFactura().getId());
            BigDecimal nuevoTotalPagado = yaPagado.add(pago.getMonto());
            if (nuevoTotalPagado.compareTo(pago.getFactura().getTotal()) > 0) {
                BigDecimal disponible = pago.getFactura().getTotal().subtract(yaPagado);
                throw new RuntimeException(
                        "No se puede marcar como Pagado: excede el saldo pendiente de la factura. Saldo disponible: "
                                + disponible);
            }
        }

        // Una conciliacion solo vale sobre dinero recibido: un pago que se confirma ahora entra sin conciliar
        // (datos antiguos podian conservar la marca de cuando estuvo Pagado).
        if (estado == EstadoPago.Pagado && pago.getEstado() != EstadoPago.Pagado) {
            pago.setConciliadoEn(null);
            pago.setConciliadoPorUsuarioId(null);
        }

        boolean confirmaAhora = estado == EstadoPago.Pagado && pago.getEstado() != EstadoPago.Pagado;
        pago.setEstado(estado);
        Pago guardado = pagoRepository.save(pago);
        if (confirmaAhora) {
            registrarIngresoTesoreria(guardado);
        }
        return toResponseDTO(guardado);
    }

    // Los pagos NO se borran: se anulan con motivo (queda fecha y usuario) y dejan de sumar al saldo.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PagoResponseDTO anular(Integer id, String motivo) {
        String m = FacturaService.validarMotivo(motivo);
        Pago pago = bloquearFacturaYLeerPago(id);
        if (pago.getEstado() == EstadoPago.Anulado) {
            throw new RuntimeException("El pago ya esta anulado");
        }
        // F0-2: lo que ya se verifico contra el banco no se anula sin quitar antes la conciliacion.
        if (estaConciliado(pago)) {
            throw new RuntimeException("El pago #" + pago.getId() + " de la factura "
                    + pago.getFactura().getNumeroFactura() + " está conciliado con el banco y no se puede anular. "
                    + "Primero quita la conciliación en Pagos (requiere el permiso «conciliar pagos») "
                    + "y repite la anulación.");
        }
        if (pago.getEstado() == EstadoPago.Pagado) {
            cajaService.exigirDiaAbierto(pago.getFecha());
        }

        pago.setEstado(EstadoPago.Anulado);
        pago.setMotivoAnulacion(m);
        pago.setFechaAnulacion(java.time.LocalDateTime.now());
        pago.setAnuladoPorUsuarioId(FacturaService.usuarioActualId());
        Pago anulado = pagoRepository.save(pago);
        tesoreria.anularPorOrigen(com.varcal.cheermanager.Models.Tesoreria.MovimientoDinero.ORIGEN_PAGO, id);
        return toResponseDTO(anulado);
    }

    /**
     * Para confirmar o anular: primero bloquea la factura (mismo bloqueo que registrarPago) y SOLO DESPUES lee el
     * pago. Asi esas operaciones van en serie y cada una ve lo que dejo la anterior. Quien llame debe abrir la
     * transaccion en READ_COMMITTED: con el REPEATABLE_READ de MySQL, la primera lectura fija una foto de los datos
     * y la suma de pagos no veria lo confirmado mientras se esperaba el bloqueo.
     * Si ya hay una transaccion abierta se usa la de quien llama: la anulacion de ventas tambien es READ_COMMITTED
     * y bloquea la factura antes de leer sus pagos.
     */
    private Pago bloquearFacturaYLeerPago(Integer id) {
        Integer facturaId = pagoRepository.buscarFacturaId(id)
                .orElseThrow(() -> new RuntimeException("Pago no encontrado con ID: " + id));
        facturaRepository.findByIdForUpdate(facturaId);
        return pagoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Pago no encontrado con ID: " + id));
    }

    // Saldo pendiente de una factura: total de la factura menos lo ya pagado
    // (solo pagos en estado "Pagado"). Lo usa el frontend para saber cuánto le
    // falta cobrar a una persona.
    public BigDecimal calcularSaldoPendiente(Integer facturaId) {
        Factura factura = facturaRepository.findById(facturaId)
                .orElseThrow(() -> new RuntimeException("Factura no encontrada con ID: " + facturaId));
        if (Boolean.TRUE.equals(factura.getAnulada())) {
            return BigDecimal.ZERO; // una factura anulada no se cobra: igual que en la lista de facturas
        }
        BigDecimal yaPagado = pagoRepository.sumarMontoPagadoPorFactura(facturaId);
        return factura.getTotal().subtract(yaPagado).max(BigDecimal.ZERO);
    }

    /** Para listas: UNA consulta de sumas por todas las facturas implicadas, no una por pago. */
    private List<PagoResponseDTO> toResponseDTOs(List<Pago> pagos) {
        if (pagos.isEmpty()) {
            return List.of();
        }
        Map<Integer, BigDecimal> pagado = pagoRepository.pagadoPorFacturas(
                pagos.stream().map(p -> p.getFactura().getId()).toList());
        return pagos.stream()
                .map(p -> construirDTO(p, pagado.getOrDefault(p.getFactura().getId(), BigDecimal.ZERO)))
                .collect(Collectors.toList());
    }

    private PagoResponseDTO toResponseDTO(Pago pago) {
        return construirDTO(pago, pagoRepository.sumarMontoPagadoPorFactura(pago.getFactura().getId()));
    }

    private PagoResponseDTO construirDTO(Pago pago, BigDecimal yaPagado) {
        PagoResponseDTO dto = new PagoResponseDTO();
        dto.setId(pago.getId());

        Factura factura = pago.getFactura();
        dto.setFacturaId(factura.getId());
        dto.setNumeroFactura(factura.getNumeroFactura());
        dto.setTotalFactura(factura.getTotal());

        dto.setTipoPagoId(pago.getTipoPago().getId());
        dto.setTipoPago(pago.getTipoPago().getTipo());

        dto.setMetodoPagoId(pago.getMetodoPago().getId());
        dto.setMetodoPago(pago.getMetodoPago().getMetodo());

        dto.setFecha(pago.getFecha());
        dto.setEstado(pago.getEstado().name());
        dto.setMonto(pago.getMonto());

        dto.setSaldoPendienteFactura(factura.getTotal().subtract(yaPagado));
        dto.setMotivoAnulacion(pago.getMotivoAnulacion());
        dto.setFechaAnulacion(pago.getFechaAnulacion());
        dto.setReferencia(pago.getReferencia());
        dto.setConciliado(estaConciliado(pago));
        dto.setConciliadoEn(estaConciliado(pago) ? pago.getConciliadoEn() : null);

        return dto;

    }

    /** Conciliado = dinero recibido (Pagado) y cruzado con el banco. Una marca antigua en otro estado no cuenta. */
    private static boolean estaConciliado(Pago pago) {
        return pago.getEstado() == EstadoPago.Pagado && pago.getConciliadoEn() != null;
    }

    /** Referencia del comprobante: sin espacios sobrantes, vacia = null y maximo 100 caracteres (largo de la columna). */
    static String recortarReferencia(String referencia) {
        if (referencia == null) {
            return null;
        }
        String r = referencia.trim();
        if (r.isEmpty()) {
            return null;
        }
        return r.length() > 100 ? r.substring(0, 100) : r;
    }
}
