package com.varcal.cheermanager.Service.Org_dep;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Org_dep.Inscripcion;
import com.varcal.cheermanager.repository.Org_dep.InscripcionRepository;

/** Cierra (Activa -> Inactiva) las inscripciones cuya fecha de vencimiento ya paso (fin de temporada). */
@Service
public class InscripcionVencimientoService {

    private final InscripcionRepository inscripciones;

    public InscripcionVencimientoService(InscripcionRepository inscripciones) {
        this.inscripciones = inscripciones;
    }

    @Transactional
    public int vencerHasta(LocalDate hoy) {
        List<Inscripcion> vencidas = inscripciones.findByEstadoAndFechaVencimientoBefore(Inscripcion.EstadoInscripcion.Activa, hoy);
        vencidas.forEach(i -> i.setEstado(Inscripcion.EstadoInscripcion.Inactiva));
        inscripciones.saveAll(vencidas);
        return vencidas.size();
    }
}
