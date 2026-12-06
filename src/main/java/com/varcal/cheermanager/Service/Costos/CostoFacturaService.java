package com.varcal.cheermanager.Service.Costos;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Costos.CentroCosto;
import com.varcal.cheermanager.Models.Costos.DistribucionCosto;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Org_dep.DeportistaPerteneceGrupo;
import com.varcal.cheermanager.Service.Contabilidad.PeriodoContableService;
import com.varcal.cheermanager.repository.Eventos.EventoRepository;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

/**
 * Centro de costo de cada factura (F2 2.2). Al emitirla se guarda una FOTO FIJA de su reparto, asi cambiar despues a un
 * deportista de grupo no mueve lo ya facturado:
 *  - venta de tienda -> Administracion;
 *  - cobro de un evento -> el centro del evento;
 *  - mensualidad, inscripcion y demas cobros a un deportista -> el centro de cada grupo en el que estaba EL DIA de la
 *    emision, en partes iguales si estaba en varios;
 *  - sin dato (persona que no es deportista, deportista sin grupo ese dia) -> sin asignar.
 * Quien tenga gestionar_centros_costo puede corregirlo a mano, salvo en un mes ya entregado al contador.
 * Informe de gestion, no contable.
 */
@Service
public class CostoFacturaService {
    private static final Logger log = LoggerFactory.getLogger(CostoFacturaService.class);

    private final CentroCostoService centros;
    private final DeportistaRepository deportistas;
    private final DeportistaPerteneceGrupoRepository membresias;
    private final EventoRepository eventos;
    private final FacturaRepository facturas;
    private final PeriodoContableService periodos;

    public CostoFacturaService(CentroCostoService centros, DeportistaRepository deportistas,
                               DeportistaPerteneceGrupoRepository membresias, EventoRepository eventos,
                               FacturaRepository facturas, PeriodoContableService periodos) {
        this.centros = centros;
        this.deportistas = deportistas;
        this.membresias = membresias;
        this.eventos = eventos;
        this.facturas = facturas;
        this.periodos = periodos;
    }

    /** Centros que le corresponden a la factura segun las reglas de arriba (vacio = sin asignar). */
    List<CentroCosto> centrosDe(Factura f) {
        List<CentroCosto> salida = new ArrayList<>();
        if ("TIENDA".equals(f.getConcepto())) {
            salida.add(centros.centroAdministracion());
            return salida;
        }
        if (f.getEventoId() != null) {
            String nombre = eventos.findById(f.getEventoId()).map(e -> e.getNombre()).orElse(null);
            salida.add(centros.centroDeEvento(f.getEventoId(), nombre));
            return salida;
        }
        if (f.getPersona() == null || f.getPersona().getId() == null || f.getFechaEmision() == null) return salida;
        var deportista = deportistas.findByPersonaId(f.getPersona().getId());
        if (deportista.isEmpty()) return salida;
        for (DeportistaPerteneceGrupo m : membresias.vigentesEn(deportista.get().getId(), f.getFechaEmision())) {
            salida.add(centros.centroDeGrupo(m.getGrupo().getId(), m.getGrupo().getNombre()));
        }
        return salida;
    }

    /**
     * Se llama justo despues de guardar la factura. Nunca debe impedir facturar: si algo falla, la factura queda
     * sin asignar y se puede corregir a mano.
     */
    public void asignarAlEmitir(Factura f) {
        if (f == null || f.getId() == null) return;
        try {
            List<Integer> ids = centrosDe(f).stream().map(CentroCosto::getId).toList();
            if (!ids.isEmpty()) {
                centros.repartirEnPartesIguales(DistribucionCosto.FACTURA, f.getId(), f.getTotal(), ids);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo asignar centro de costo a la factura {}: {}", f.getId(), e.getMessage());
        }
    }

    /** Si el total de la factura cambia (cambio de plan antes de pagar), el reparto se recalcula con los mismos porcentajes. */
    public void totalCambiado(Factura f) {
        if (f == null || f.getId() == null || f.getTotal() == null || f.getTotal().signum() <= 0) return;
        try {
            centros.reescalar(DistribucionCosto.FACTURA, f.getId(), f.getTotal());
        } catch (RuntimeException e) {
            log.warn("No se pudo reescalar el centro de costo de la factura {}: {}", f.getId(), e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public CentroCostoService.Reparto reparto(Integer facturaId) {
        Factura f = buscar(facturaId);
        return centros.obtener(DistribucionCosto.FACTURA, f.getId(), f.getTotal());
    }

    /** Corrige el reparto (sin lineas = sin asignar). Una factura anulada o de un mes entregado no se toca. */
    @Transactional
    public CentroCostoService.Reparto repartir(Integer facturaId, List<CentroCostoService.LineaRequest> lineas) {
        Factura f = buscar(facturaId);
        if (Boolean.TRUE.equals(f.getAnulada())) throw new IllegalArgumentException("La factura está anulada: no se puede repartir");
        LocalDate emision = f.getFechaEmision();
        periodos.exigirAbierto(emision);
        return centros.reemplazar(DistribucionCosto.FACTURA, f.getId(), f.getTotal(), lineas);
    }

    private Factura buscar(Integer id) {
        return facturas.findById(id == null ? -1 : id).orElseThrow(() -> new IllegalArgumentException("Factura no encontrada"));
    }
}
