package com.varcal.cheermanager.Service.Perfil;

import com.varcal.cheermanager.Models.Financiero.PlanPago;
import com.varcal.cheermanager.Models.Org_dep.Nivel;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.DocumentoDeportista;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.DatosEstado;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.Vencimiento;
import com.varcal.cheermanager.Service.Persona.DocumentoDeportistaService;
import com.varcal.cheermanager.repository.Financiero.PlanPagoRepository;
import com.varcal.cheermanager.repository.Historiales.HistorialPlanesDeportistaRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.NivelRepository;
import com.varcal.cheermanager.repository.Personas.DocumentoDeportistaRepository;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.DIAS_AVISO_DOCUMENTOS;

/** Seccion "estado" del perfil 360: nivel, grupos, planes, antiguedad y vencimiento de documentos. */
@Service
@Transactional(readOnly = true)
public class PerfilEstadoService {

    private final DeportistaPerteneceGrupoRepository membresias;
    private final NivelRepository niveles;
    private final HistorialPlanesDeportistaRepository historialPlanes;
    private final PlanPagoRepository planes;
    private final DocumentoDeportistaRepository documentos;
    private final com.varcal.cheermanager.repository.Org_dep.InscripcionRepository inscripciones;

    public PerfilEstadoService(DeportistaPerteneceGrupoRepository membresias, NivelRepository niveles, HistorialPlanesDeportistaRepository historialPlanes, PlanPagoRepository planes, DocumentoDeportistaRepository documentos, com.varcal.cheermanager.repository.Org_dep.InscripcionRepository inscripciones) {
        this.membresias = membresias;
        this.niveles = niveles;
        this.historialPlanes = historialPlanes;
        this.planes = planes;
        this.documentos = documentos;
        this.inscripciones = inscripciones;
    }

    /** {inscripcion, mensualidad}: nombres de los planes de la inscripcion activa mas reciente (null si no hay). */
    protected String[] planesDe(Integer deportistaId) {
        if (inscripciones == null) {
            return new String[] { null, null };
        }
        return inscripciones.findByDeportistaId(deportistaId.longValue()).stream()
                .filter(i -> i.getEstado() == com.varcal.cheermanager.Models.Org_dep.Inscripcion.EstadoInscripcion.Activa)
                .max(java.util.Comparator.comparing(
                        com.varcal.cheermanager.Models.Org_dep.Inscripcion::getFechaInscripcion,
                        java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())))
                .map(i -> new String[] { i.getPlanPago() == null ? null : i.getPlanPago().getNombre(),
                        i.getPlanMensualidad() == null ? null : i.getPlanMensualidad().getNombre() })
                .orElse(new String[] { null, null });
    }

    // ---------- Estado ----------

    DatosEstado estado(Deportista d, LocalDate hoy) {
        Persona p = d.getPersona();
        List<String> grupos = membresias.findByDeportistaIdAndFechaFinIsNull(d.getId()).stream()
                .filter(m -> m.getGrupo() != null).map(m -> m.getGrupo().getNombre()).toList();
        String nivel = d.getNivelActualId() == null ? null
                : niveles.findById(d.getNivelActualId()).map(Nivel::getNombre).orElse(null);
        String[] pl = planesDe(d.getId());
        String plan = pl[0];
        if (plan == null) {
            plan = historialPlanes.findByDeportistaIdAndFechaFinIsNull(d.getId())
                    .flatMap(h -> planes.findById(h.getPlanPagoId())).map(PlanPago::getNombre).orElse(null);
        }
        String planMensualidad = pl[1];
        Integer antiguedad = d.getFechaRegistro() == null ? null
                : (int) Math.max(0, Period.between(d.getFechaRegistro(), hoy).toTotalMonths());
        Integer edad = p.getFechaNacimiento() == null ? null : Period.between(p.getFechaNacimiento(), hoy).getYears();
        return new DatosEstado(d.getId(), p.getNombre() + " " + p.getApellidos(),
                d.getEstado() != null ? d.getEstado().getEstado() : null, nivel, grupos, plan, planMensualidad, d.getFechaRegistro(),
                antiguedad, edad, vencimientos(d.getId(), hoy));
    }

    /** Mismo criterio que C4: vale el ultimo registro de cada tipo; certificado medico y EPS se exigen aunque falten. */
    private List<Vencimiento> vencimientos(Integer deportistaId, LocalDate hoy) {
        Map<DocumentoDeportista.Tipo, DocumentoDeportista> ultimo = new EnumMap<>(DocumentoDeportista.Tipo.class);
        for (DocumentoDeportista doc : documentos.findByDeportistaIdOrderByIdDesc(deportistaId)) {
            if (doc.getTipo() != null) {
                ultimo.putIfAbsent(doc.getTipo(), doc);
            }
        }
        List<Vencimiento> res = new ArrayList<>();
        for (DocumentoDeportista.Tipo t : DocumentoDeportista.Tipo.values()) {
            DocumentoDeportista doc = ultimo.get(t);
            if (doc == null && !DocumentoDeportistaService.REQUERIDOS_POR_DEFECTO.contains(t)) {
                continue;
            }
            DocumentoDeportistaService.Estado e = DocumentoDeportistaService.estado(doc, hoy, DIAS_AVISO_DOCUMENTOS);
            LocalDate fv = doc == null ? null : doc.getFechaVencimiento();
            res.add(new Vencimiento(t.name(), e.name(), fv, fv == null ? null : (int) ChronoUnit.DAYS.between(hoy, fv),
                    doc == null ? null : doc.getEntidad()));
        }
        return res;
    }
}
