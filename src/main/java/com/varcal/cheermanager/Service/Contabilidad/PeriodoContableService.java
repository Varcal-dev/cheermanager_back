package com.varcal.cheermanager.Service.Contabilidad;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Contabilidad.PeriodoContable;
import com.varcal.cheermanager.Models.Contabilidad.PeriodoEvento;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.repository.Contabilidad.PeriodoContableRepository;
import com.varcal.cheermanager.repository.Contabilidad.PeriodoEventoRepository;

/**
 * Meses entregados al contador (F1 1.7). Un mes ENTREGADO bloquea gastos, pagos a terceros, egresos y traslados con
 * fecha en ese mes (los cobros siguen protegidos por el cierre de caja diario). Reabrir exige motivo y la siguiente
 * entrega sube la version.
 */
@Service
public class PeriodoContableService {

    public record EventoDTO(String tipo, Integer version, String motivo, Integer usuarioId, LocalDateTime creadoEn) {
    }

    public record PeriodoDTO(String periodo, String estado, int version, LocalDateTime entregadoEn, Integer entregadoPor,
                             LocalDateTime reabiertoEn, Integer reabiertoPor) {
    }

    private final PeriodoContableRepository periodos;
    private final PeriodoEventoRepository eventos;

    public PeriodoContableService(PeriodoContableRepository periodos, PeriodoEventoRepository eventos) {
        this.periodos = periodos;
        this.eventos = eventos;
    }

    /** Valida «YYYY-MM» y lo devuelve como YearMonth. */
    public static YearMonth parsear(String periodo) {
        try {
            if (periodo == null || !periodo.matches("\\d{4}-\\d{2}")) throw new DateTimeParseException("x", "x", 0);
            return YearMonth.parse(periodo);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("El periodo debe tener el formato AAAA-MM, por ejemplo 2026-11");
        }
    }

    /** Falla si la fecha cae en un mes ya entregado al contador. */
    @Transactional(readOnly = true)
    public void exigirAbierto(LocalDate fecha) {
        if (fecha == null) return;
        String p = YearMonth.from(fecha).toString();
        periodos.findByPeriodo(p).ifPresent(x -> {
            if (PeriodoContable.ENTREGADO.equals(x.getEstado())) {
                throw new IllegalArgumentException("El mes " + p + " ya fue entregado al contador (versión " + x.getVersion()
                        + "). Para cambiarlo, un administrador debe reabrirlo con un motivo");
            }
        });
    }

    @Transactional(readOnly = true)
    public boolean estaEntregado(YearMonth ym) {
        return periodos.findByPeriodo(ym.toString()).map(x -> PeriodoContable.ENTREGADO.equals(x.getEstado())).orElse(false);
    }

    @Transactional(readOnly = true)
    public PeriodoDTO estado(String periodo) {
        YearMonth ym = parsear(periodo);
        return periodos.findByPeriodo(ym.toString()).map(PeriodoContableService::aDto)
                .orElse(new PeriodoDTO(ym.toString(), PeriodoContable.ABIERTO, 0, null, null, null, null));
    }

    @Transactional(readOnly = true)
    public List<EventoDTO> historial(String periodo) {
        YearMonth ym = parsear(periodo);
        return eventos.findByPeriodoOrderByIdDesc(ym.toString()).stream()
                .map(e -> new EventoDTO(e.getTipo(), e.getVersion(), e.getMotivo(), e.getUsuarioId(), e.getCreadoEn())).toList();
    }

    @Transactional(readOnly = true)
    public List<PeriodoDTO> listar() {
        return periodos.findAllByOrderByPeriodoDesc().stream().map(PeriodoContableService::aDto).toList();
    }

    /** Entrega el mes (solo un mes terminado). La entrega se numera: v1, v2... tras cada reapertura. */
    @Transactional
    public PeriodoDTO entregar(String periodo, LocalDate hoy) {
        YearMonth ym = parsear(periodo);
        if (!ym.isBefore(YearMonth.from(hoy))) {
            throw new IllegalArgumentException("El mes " + ym + " aún no termina: se entrega cuando haya terminado");
        }
        PeriodoContable p = bloquear(ym.toString());
        if (PeriodoContable.ENTREGADO.equals(p.getEstado())) {
            throw new IllegalArgumentException("El mes " + ym + " ya está entregado (versión " + p.getVersion() + ")");
        }
        p.setVersion(p.getVersion() + 1);
        p.setEstado(PeriodoContable.ENTREGADO);
        p.setEntregadoPor(FacturaService.usuarioActualId());
        p.setEntregadoEn(LocalDateTime.now());
        periodos.save(p);
        evento(p, PeriodoEvento.ENTREGA, null);
        return aDto(p);
    }

    @Transactional
    public PeriodoDTO reabrir(String periodo, String motivo) {
        YearMonth ym = parsear(periodo);
        String m = FacturaService.validarMotivo(motivo);
        PeriodoContable p = bloquear(ym.toString());
        if (!PeriodoContable.ENTREGADO.equals(p.getEstado())) {
            throw new IllegalArgumentException("El mes " + ym + " no está entregado");
        }
        p.setEstado(PeriodoContable.ABIERTO);
        p.setReabiertoPor(FacturaService.usuarioActualId());
        p.setReabiertoEn(LocalDateTime.now());
        periodos.save(p);
        evento(p, PeriodoEvento.REAPERTURA, m);
        return aDto(p);
    }

    private PeriodoContable bloquear(String periodo) {
        var existente = periodos.findByPeriodoForUpdate(periodo);
        if (existente.isPresent()) return existente.get();
        try {
            PeriodoContable nuevo = new PeriodoContable();
            nuevo.setPeriodo(periodo);
            periodos.saveAndFlush(nuevo);
        } catch (DataIntegrityViolationException e) {
            // otro proceso lo creo a la vez: se usa ese
        }
        return periodos.findByPeriodoForUpdate(periodo).orElseThrow();
    }

    private void evento(PeriodoContable p, String tipo, String motivo) {
        PeriodoEvento e = new PeriodoEvento();
        e.setPeriodo(p.getPeriodo());
        e.setTipo(tipo);
        e.setVersion(p.getVersion());
        e.setMotivo(motivo);
        e.setUsuarioId(FacturaService.usuarioActualId());
        e.setCreadoEn(LocalDateTime.now());
        eventos.save(e);
    }

    private static PeriodoDTO aDto(PeriodoContable p) {
        return new PeriodoDTO(p.getPeriodo(), p.getEstado(), p.getVersion(), p.getEntregadoEn(), p.getEntregadoPor(),
                p.getReabiertoEn(), p.getReabiertoPor());
    }
}
