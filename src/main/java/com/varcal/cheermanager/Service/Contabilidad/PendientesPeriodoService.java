package com.varcal.cheermanager.Service.Contabilidad;

import java.time.YearMonth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Financiero.Pago;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;

/** Lo que el contador va a encontrar pendiente en un mes. Solo se avisa: no impide entregar. */
@Service
public class PendientesPeriodoService {

    public record Pendientes(long gastosPorAprobar, long gastosSinSoporte, long sinConciliar) {
    }

    private final ObligacionRepository obligaciones;
    private final MovimientoDineroRepository movimientos;
    private final PagoRepository pagos;

    public PendientesPeriodoService(ObligacionRepository obligaciones, MovimientoDineroRepository movimientos, PagoRepository pagos) {
        this.obligaciones = obligaciones;
        this.movimientos = movimientos;
        this.pagos = pagos;
    }

    @Transactional(readOnly = true)
    public Pendientes calcular(YearMonth ym) {
        var d = ym.atDay(1);
        var h = ym.atEndOfMonth();
        long movs = movimientos.conciliablesEnRango(d, h).stream().filter(m -> m.getConciliadoEn() == null).count();
        long pgs = pagos.findNoEfectivoPagadosEnRango(d, h).stream().filter((Pago p) -> p.getConciliadoEn() == null).count();
        return new Pendientes(obligaciones.contarPorAprobar(d, h), obligaciones.contarSinSoporte(d, h), movs + pgs);
    }
}
