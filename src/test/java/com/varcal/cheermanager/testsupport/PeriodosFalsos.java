package com.varcal.cheermanager.testsupport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.varcal.cheermanager.Models.Contabilidad.PeriodoContable;
import com.varcal.cheermanager.Models.Contabilidad.PeriodoEvento;
import com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService;
import com.varcal.cheermanager.repository.Contabilidad.PeriodoContableRepository;
import com.varcal.cheermanager.repository.Contabilidad.PeriodoEventoRepository;
import com.varcal.cheermanager.testsupport.Fakes.Repo;

/** PeriodoContableService REAL sobre repositorios en memoria. Por defecto ningun mes esta entregado. */
public final class PeriodosFalsos {
    public final List<PeriodoContable> filas = new ArrayList<>();
    public final List<PeriodoEvento> eventos = new ArrayList<>();
    public final PeriodoContableService servicio;
    private int seq = 1;

    public PeriodosFalsos() {
        var repo = Fakes.proxy(PeriodoContableRepository.class, new Repo()
                .on("findByPeriodo", a -> filas.stream().filter(p -> p.getPeriodo().equals(a[0])).findFirst())
                .on("findByPeriodoForUpdate", a -> filas.stream().filter(p -> p.getPeriodo().equals(a[0])).findFirst())
                .on("save", a -> a[0])
                .on("saveAndFlush", a -> {
                    PeriodoContable p = (PeriodoContable) a[0];
                    if (p.getId() == null) { p.setId(seq++); filas.add(p); }
                    return p;
                })
                .on("findAllByOrderByPeriodoDesc", a -> filas.stream().sorted(Comparator.comparing(PeriodoContable::getPeriodo).reversed()).toList()));
        var evRepo = Fakes.proxy(PeriodoEventoRepository.class, new Repo()
                .on("save", a -> { PeriodoEvento e = (PeriodoEvento) a[0]; e.setId(seq++); eventos.add(e); return e; })
                .on("findByPeriodoOrderByIdDesc", a -> eventos.stream().filter(e -> e.getPeriodo().equals(a[0]))
                        .sorted(Comparator.comparing(PeriodoEvento::getId).reversed()).toList()));
        servicio = new PeriodoContableService(repo, evRepo);
    }

    /** Deja el mes ENTREGADO sin pasar por las validaciones (para probar bloqueos). */
    public void entregado(String periodo) {
        PeriodoContable p = new PeriodoContable();
        p.setId(seq++);
        p.setPeriodo(periodo);
        p.setEstado(PeriodoContable.ENTREGADO);
        p.setVersion(1);
        filas.add(p);
    }
}
