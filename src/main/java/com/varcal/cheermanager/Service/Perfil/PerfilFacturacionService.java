package com.varcal.cheermanager.Service.Perfil;

import com.varcal.cheermanager.DTO.Financiero.FacturaResponseDTO;
import com.varcal.cheermanager.DTO.Financiero.PagoResponseDTO;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.Service.Financiero.PagoService;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.DatosFacturacion;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.FacturaPendiente;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.PagoReciente;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.MAX_FILAS;

/** Seccion "facturacion" del perfil 360: saldo, mora, proximo vencimiento y ultimos pagos. */
@Service
@Transactional(readOnly = true)
public class PerfilFacturacionService {

    private final FacturaService facturaService;
    private final PagoService pagoService;

    public PerfilFacturacionService(FacturaService facturaService, PagoService pagoService) {
        this.facturaService = facturaService;
        this.pagoService = pagoService;
    }

    protected List<FacturaResponseDTO> facturasDe(Integer personaId) {
        return facturaService.listarPorPersona(personaId);
    }

    protected List<PagoResponseDTO> pagosDe(Integer personaId) {
        return pagoService.listarPorPersona(personaId);
    }

    DatosFacturacion facturacion(Deportista d, boolean conPagos, LocalDate hoy) {
        Integer personaId = d.getPersona().getId();
        BigDecimal saldo = BigDecimal.ZERO;
        BigDecimal montoMora = BigDecimal.ZERO;
        int enMora = 0;
        List<FacturaResponseDTO> conSaldo = new ArrayList<>();
        for (FacturaResponseDTO f : facturasDe(personaId)) {
            if (Boolean.TRUE.equals(f.getAnulada())) {
                continue;
            }
            BigDecimal s = f.getSaldoPendiente() == null ? BigDecimal.ZERO : f.getSaldoPendiente();
            if (s.signum() <= 0) {
                continue;
            }
            saldo = saldo.add(s);
            conSaldo.add(f);
            if ("EN_MORA".equals(f.getEstadoCuenta())) {
                enMora++;
                montoMora = montoMora.add(s);
            }
        }
        conSaldo.sort(Comparator.comparing(FacturaResponseDTO::getFechaVencimiento,
                Comparator.nullsLast(Comparator.<LocalDate>naturalOrder())));
        LocalDate proximo = conSaldo.stream().filter(f -> !"EN_MORA".equals(f.getEstadoCuenta()))
                .map(FacturaResponseDTO::getFechaVencimiento).filter(Objects::nonNull).filter(v -> !v.isBefore(hoy))
                .min(Comparator.<LocalDate>naturalOrder()).orElse(null);
        List<FacturaPendiente> pendientes = conSaldo.stream().limit(MAX_FILAS)
                .map(f -> new FacturaPendiente(f.getId(), f.getNumeroFactura(), f.getConcepto(), f.getDescripcion(),
                        f.getFechaVencimiento(), f.getSaldoPendiente(), f.getEstadoCuenta(), f.getDiasMora()))
                .toList();
        List<PagoReciente> pagos = null;
        if (conPagos) {
            pagos = pagosDe(personaId).stream().filter(p -> !"Anulado".equals(p.getEstado()))
                    .sorted(Comparator.comparing(PagoResponseDTO::getFecha,
                            Comparator.nullsFirst(Comparator.<LocalDate>naturalOrder())).reversed())
                    .limit(MAX_FILAS).map(p -> new PagoReciente(p.getId(), p.getFecha(), p.getNumeroFactura(),
                            p.getMetodoPago(), p.getMonto(), p.getEstado()))
                    .toList();
        }
        return new DatosFacturacion(saldo, enMora, montoMora, proximo, pendientes, pagos);
    }
}
