package com.varcal.cheermanager.Service.Evaluaciones;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Clubes.Interesado;
import com.varcal.cheermanager.Models.Evaluaciones.EvaluacionPlantillaCriterio;
import com.varcal.cheermanager.Models.Evaluaciones.TryoutCandidato;
import com.varcal.cheermanager.Models.Evaluaciones.TryoutPuntaje;
import com.varcal.cheermanager.repository.Clubes.InteresadoRepository;
import com.varcal.cheermanager.repository.Evaluaciones.EvaluacionPlantillaCriterioRepository;
import com.varcal.cheermanager.repository.Evaluaciones.EvaluacionPlantillaRepository;
import com.varcal.cheermanager.repository.Evaluaciones.TryoutCandidatoRepository;
import com.varcal.cheermanager.repository.Evaluaciones.TryoutPuntajeRepository;

/**
 * D6: el tryout como prueba de ingreso. Un interesado se evalua con los criterios de una plantilla y el club decide
 * APROBADO o RECHAZADO. Aprobado queda listo para "Convertir en deportista"; rechazado pasa a Descartado con la nota.
 */
@Service
public class TryoutCandidatoService {

    public record PuntajeEntrada(Integer criterioId, Integer puntaje) {
    }

    public record CandidatoFila(Integer id, Integer interesadoId, String nombre, String contacto, String decision, String nota,
            Map<Integer, Integer> puntajes, Double promedio, int evaluados, int totalCriterios, boolean completo,
            Integer deportistaId) {
    }

    private final TryoutCandidatoRepository candidatos;
    private final TryoutPuntajeRepository puntajes;
    private final EvaluacionPlantillaRepository plantillas;
    private final EvaluacionPlantillaCriterioRepository items;
    private final InteresadoRepository interesados;

    public TryoutCandidatoService(TryoutCandidatoRepository candidatos, TryoutPuntajeRepository puntajes,
            EvaluacionPlantillaRepository plantillas, EvaluacionPlantillaCriterioRepository items,
            InteresadoRepository interesados) {
        this.candidatos = candidatos;
        this.puntajes = puntajes;
        this.plantillas = plantillas;
        this.items = items;
        this.interesados = interesados;
    }

    @Transactional
    public TryoutCandidato agregar(Integer plantillaId, Integer interesadoId, LocalDate fecha) {
        if (fecha == null) throw new IllegalArgumentException("Indica la fecha del tryout");
        plantillas.findById(plantillaId).orElseThrow(() -> new IllegalArgumentException("Plantilla no encontrada"));
        Interesado i = interesados.findById(interesadoId).orElseThrow(() -> new IllegalArgumentException("Interesado no encontrado"));
        if (i.getEstado() == Interesado.Estado.INSCRITO || i.getEstado() == Interesado.Estado.DESCARTADO) {
            throw new IllegalArgumentException("El interesado ya esta " + (i.getEstado() == Interesado.Estado.INSCRITO ? "inscrito" : "descartado"));
        }
        if (candidatos.existsByPlantillaIdAndInteresadoIdAndFecha(plantillaId, interesadoId, fecha)) {
            throw new IllegalArgumentException("Ya esta en el tryout de esa fecha");
        }
        TryoutCandidato c = new TryoutCandidato();
        c.setPlantillaId(plantillaId);
        c.setInteresadoId(interesadoId);
        c.setFecha(fecha);
        return candidatos.save(c);
    }

    @Transactional
    public void quitar(Integer candidatoId) {
        TryoutCandidato c = buscar(candidatoId);
        if (!"PENDIENTE".equals(c.getDecision())) {
            throw new IllegalArgumentException("Ya tiene decision: no se puede quitar del tryout");
        }
        candidatos.delete(c);
    }

    /** Guarda (reemplaza) los puntajes enviados; cada criterio debe ser de la plantilla y el puntaje de 0 a 10. */
    @Transactional
    public void guardarPuntajes(Integer candidatoId, List<PuntajeEntrada> entradas) {
        TryoutCandidato c = buscar(candidatoId);
        if (!"PENDIENTE".equals(c.getDecision())) {
            throw new IllegalArgumentException("Ya tiene decision: los puntajes no se pueden cambiar");
        }
        if (entradas == null || entradas.isEmpty()) throw new IllegalArgumentException("No hay puntajes para guardar");
        Set<Integer> validos = items.findByPlantillaIdOrderByOrdenAsc(c.getPlantillaId()).stream()
                .map(pc -> pc.getCriterio().getId()).collect(Collectors.toSet());
        Map<Integer, TryoutPuntaje> actuales = new HashMap<>();
        puntajes.findByCandidatoId(candidatoId).forEach(p -> actuales.put(p.getCriterioId(), p));
        for (PuntajeEntrada e : entradas) {
            if (e == null || e.criterioId() == null || !validos.contains(e.criterioId())) {
                throw new IllegalArgumentException("El criterio no pertenece a la plantilla del tryout");
            }
            if (e.puntaje() == null || e.puntaje() < 0 || e.puntaje() > 10) {
                throw new IllegalArgumentException("El puntaje debe estar entre 0 y 10");
            }
            TryoutPuntaje p = actuales.getOrDefault(e.criterioId(), new TryoutPuntaje());
            p.setCandidatoId(candidatoId);
            p.setCriterioId(e.criterioId());
            p.setPuntaje(e.puntaje());
            puntajes.save(p);
        }
    }

    /** Decide: APROBADO deja al interesado listo para convertir; RECHAZADO lo descarta con la nota. Solo con la evaluacion completa. */
    @Transactional
    public TryoutCandidato decidir(Integer candidatoId, String decision, String nota) {
        TryoutCandidato c = buscar(candidatoId);
        if (!"PENDIENTE".equals(c.getDecision())) throw new IllegalArgumentException("Este candidato ya tiene decision");
        String d = decision == null ? "" : decision.trim().toUpperCase();
        if (!d.equals("APROBADO") && !d.equals("RECHAZADO")) throw new IllegalArgumentException("La decision es APROBADO o RECHAZADO");
        int total = items.findByPlantillaIdOrderByOrdenAsc(c.getPlantillaId()).size();
        if (puntajes.findByCandidatoId(candidatoId).size() < total) {
            throw new IllegalArgumentException("Faltan criterios por evaluar: completa el tryout antes de decidir");
        }
        if (nota != null && nota.length() > 300) throw new IllegalArgumentException("La nota no puede pasar de 300 caracteres");
        Interesado i = interesados.findById(c.getInteresadoId()).orElseThrow(() -> new IllegalArgumentException("Interesado no encontrado"));
        if (i.getEstado() == Interesado.Estado.INSCRITO) throw new IllegalArgumentException("El interesado ya fue inscrito");
        c.setDecision(d);
        c.setNota(nota == null || nota.isBlank() ? null : nota.trim());
        c.setDecididoEn(LocalDateTime.now());
        if (d.equals("APROBADO")) {
            i.setEstado(Interesado.Estado.ASISTIO);
        } else {
            i.setEstado(Interesado.Estado.DESCARTADO);
            String motivo = "Tryout rechazado" + (c.getNota() == null ? "" : ": " + c.getNota());
            i.setNotas(motivo.length() > 500 ? motivo.substring(0, 500) : motivo);
        }
        i.setFechaActualizacion(LocalDateTime.now());
        interesados.save(i);
        return candidatos.save(c);
    }

    /**
     * Ranking de una fecha. Va primero quien tiene TODOS los criterios evaluados (por promedio); los incompletos
     * quedan despues y marcados, para que 1 criterio de 10 no gane a quien fue evaluado completo.
     */
    @Transactional(readOnly = true)
    public List<CandidatoFila> listar(Integer plantillaId, LocalDate fecha) {
        if (fecha == null) throw new IllegalArgumentException("Indica la fecha");
        int total = items.findByPlantillaIdOrderByOrdenAsc(plantillaId).size();
        List<TryoutCandidato> lista = candidatos.findByPlantillaIdAndFecha(plantillaId, fecha);
        Map<Integer, Map<Integer, Integer>> pts = new HashMap<>();
        if (!lista.isEmpty()) {
            for (TryoutPuntaje p : puntajes.findByCandidatoIdIn(lista.stream().map(TryoutCandidato::getId).toList())) {
                pts.computeIfAbsent(p.getCandidatoId(), k -> new HashMap<>()).put(p.getCriterioId(), p.getPuntaje());
            }
        }
        Map<Integer, Interesado> ints = new HashMap<>();
        interesados.findAllById(lista.stream().map(TryoutCandidato::getInteresadoId).toList()).forEach(i -> ints.put(i.getId(), i));
        List<CandidatoFila> filas = new ArrayList<>();
        for (TryoutCandidato c : lista) {
            Map<Integer, Integer> m = pts.getOrDefault(c.getId(), Map.of());
            Double prom = m.isEmpty() ? null : Math.round(m.values().stream().mapToInt(Integer::intValue).average().orElse(0) * 100.0) / 100.0;
            Interesado i = ints.get(c.getInteresadoId());
            filas.add(new CandidatoFila(c.getId(), c.getInteresadoId(), i == null ? "?" : i.getDeportistaNombre(),
                    i == null ? "" : i.getContactoNombre() + " · " + i.getContactoTelefono(), c.getDecision(), c.getNota(), m, prom,
                    m.size(), total, total > 0 && m.size() >= total, i == null ? null : i.getDeportistaId()));
        }
        filas.sort(Comparator.comparing(CandidatoFila::completo).reversed()
                .thenComparing(Comparator.comparing((CandidatoFila f) -> f.promedio() == null ? -1.0 : f.promedio()).reversed()));
        return filas;
    }

    private TryoutCandidato buscar(Integer id) {
        return candidatos.findById(id).orElseThrow(() -> new IllegalArgumentException("Candidato no encontrado"));
    }
}
