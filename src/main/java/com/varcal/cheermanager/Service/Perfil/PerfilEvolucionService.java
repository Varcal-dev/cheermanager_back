package com.varcal.cheermanager.Service.Perfil;

import com.varcal.cheermanager.Models.Evaluaciones.Evaluacion;
import com.varcal.cheermanager.Models.Evaluaciones.Habilidades.EvaluacionHabilidad;
import com.varcal.cheermanager.Models.Org_dep.Nivel;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Evaluaciones.Habilidades.EvaluacionHabilidadService;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.AprendidasMes;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.AvanceNivel;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.DatosEvolucion;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.Posicion;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.PromedioCategoria;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.PuntoEvolucion;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.ResumenHabilidades;
import com.varcal.cheermanager.Service.Ranking.RankingService;
import com.varcal.cheermanager.repository.Evaluaciones.EvaluacionRepository;
import com.varcal.cheermanager.repository.Evaluaciones.Habilidades.EvaluacionHabilidadRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.MAX_PUNTOS_EVOLUCION;
import static com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.MESES_HISTORIA;

/** Seccion "evolucion" del perfil 360: evaluaciones, habilidades aprendidas y posicion en el ranking. */
@Service
@Transactional(readOnly = true)
public class PerfilEvolucionService {

    private final EvaluacionRepository evaluaciones;
    private final EvaluacionHabilidadRepository evaluacionesHabilidad;
    private final EvaluacionHabilidadService habilidadService;
    private final RankingService rankingService;

    public PerfilEvolucionService(EvaluacionRepository evaluaciones, EvaluacionHabilidadRepository evaluacionesHabilidad, EvaluacionHabilidadService habilidadService, RankingService rankingService) {
        this.evaluaciones = evaluaciones;
        this.evaluacionesHabilidad = evaluacionesHabilidad;
        this.habilidadService = habilidadService;
        this.rankingService = rankingService;
    }

    protected EvaluacionHabilidadService.EstadoDeportista habilidadesDe(Integer deportistaId) {
        return habilidadService.estadoDeDeportista(deportistaId);
    }

    protected RankingService.RankingHabilidades rankingHabilidadesAnioActual() {
        return rankingService.rankingHabilidades(null, null);
    }

    // ---------- Evolucion tecnica ----------

    DatosEvolucion evolucion(Deportista d, LocalDate hoy, boolean conRanking) {
        TreeMap<LocalDate, List<Integer>> porFecha = new TreeMap<>();
        Map<String, List<Integer>> porCategoria = new LinkedHashMap<>();
        List<Integer> todos = new ArrayList<>();
        for (Evaluacion e : evaluaciones.findByDeportistaIdOrderByFechaDesc(d.getId())) {
            if (e.getPuntajeObtenido() == null || e.getFecha() == null) {
                continue;
            }
            int v = e.getPuntajeObtenido();
            String cat = e.getCriterioEvaluacion() != null && e.getCriterioEvaluacion().getCategoria() != null
                    ? e.getCriterioEvaluacion().getCategoria().getCategoria() : "Sin categoría";
            porFecha.computeIfAbsent(e.getFecha(), k -> new ArrayList<>()).add(v);
            porCategoria.computeIfAbsent(cat, k -> new ArrayList<>()).add(v);
            todos.add(v);
        }
        List<PuntoEvolucion> puntos = new ArrayList<>();
        porFecha.forEach((f, vs) -> puntos.add(new PuntoEvolucion(f, redondear(media(vs)))));
        List<PuntoEvolucion> serie = puntos.size() > MAX_PUNTOS_EVOLUCION
                ? new ArrayList<>(puntos.subList(puntos.size() - MAX_PUNTOS_EVOLUCION, puntos.size())) : puntos;
        List<PromedioCategoria> categorias = new ArrayList<>();
        porCategoria.forEach((c, vs) -> categorias.add(new PromedioCategoria(c, redondear(media(vs)), vs.size())));

        int aprendidasAnio = 0;
        YearMonth actual = YearMonth.from(hoy);
        Map<YearMonth, Integer> porMes = new LinkedHashMap<>();
        for (int i = MESES_HISTORIA - 1; i >= 0; i--) {
            porMes.put(actual.minusMonths(i), 0);
        }
        // "Aprender" = la primera evaluacion en que llega a dominada (>= 85% del valor inicial), como en el ranking C12.
        Set<Integer> yaVistas = new HashSet<>();
        for (EvaluacionHabilidad ev : evaluacionesHabilidad.findByDeportistaIdOrderByFechaAscIdAsc(d.getId())) {
            if (ev.getHabilidad() == null || ev.getValorInicial() == null || ev.getValorInicial().signum() <= 0
                    || ev.getPuntaje() == null || ev.getFecha() == null) {
                continue;
            }
            boolean dominada = ev.getPuntaje()
                    .compareTo(ev.getValorInicial().multiply(EvaluacionHabilidadService.UMBRAL_DOMINADA)) >= 0;
            if (!dominada || !yaVistas.add(ev.getHabilidad().getId())) {
                continue;
            }
            porMes.computeIfPresent(YearMonth.from(ev.getFecha()), (k, n) -> n + 1);
            if (ev.getFecha().getYear() == hoy.getYear()) {
                aprendidasAnio++;
            }
        }
        List<AprendidasMes> aprendidasPorMes = new ArrayList<>();
        porMes.forEach((ym, n) -> aprendidasPorMes.add(new AprendidasMes(ym.toString(), n)));

        Posicion posicion = null;
        if (conRanking) {
            RankingService.RankingHabilidades r = rankingHabilidadesAnioActual();
            int mias = r.filas().stream().filter(f -> d.getId().equals(f.deportistaId()))
                    .mapToInt(RankingService.AprendizajeFila::cantidad).findFirst().orElse(0);
            Integer lugar = mias == 0 ? null : 1 + (int) r.filas().stream().filter(f -> f.cantidad() > mias).count();
            posicion = new Posicion(r.anio(), mias, lugar, r.filas().size());
        }
        return new DatosEvolucion(todos.isEmpty() ? null : redondear(media(todos)), todos.size(), serie, categorias,
                habilidades(d.getId(), aprendidasAnio), aprendidasPorMes, posicion);
    }

    private ResumenHabilidades habilidades(Integer deportistaId, int aprendidasAnio) {
        EvaluacionHabilidadService.EstadoDeportista est = habilidadesDe(deportistaId);
        int dominadas = (int) est.habilidades().stream()
                .filter(h -> EvaluacionHabilidadService.DOMINADA.equals(h.estado())).count();
        int enDesarrollo = (int) est.habilidades().stream()
                .filter(h -> EvaluacionHabilidadService.EN_DESARROLLO.equals(h.estado())).count();
        List<AvanceNivel> porNivel = est.porNivel().stream()
                .sorted(Comparator.comparing(EvaluacionHabilidadService.ProgresoNivel::nivel))
                .map(n -> new AvanceNivel(n.nivel(), n.totalCatalogo(), n.evaluadas(), n.dominadas(),
                        n.totalCatalogo() == 0 ? 0 : (int) Math.round(n.dominadas() * 100.0 / n.totalCatalogo())))
                .toList();
        long totalCatalogo = porNivel.stream().mapToLong(AvanceNivel::totalCatalogo).sum();
        // Nivel en curso: el primero (N1..N4) que todavia no tiene todas sus habilidades dominadas.
        AvanceNivel enCurso = porNivel.stream().filter(n -> n.dominadas() < n.totalCatalogo()).findFirst()
                .orElse(porNivel.isEmpty() ? null : porNivel.get(porNivel.size() - 1));
        return new ResumenHabilidades(dominadas, enDesarrollo, est.habilidades().size(), totalCatalogo,
                enCurso == null ? null : enCurso.nivel(), enCurso == null ? null : enCurso.porcentaje(), porNivel,
                aprendidasAnio);
    }

    private static double media(List<Integer> xs) {
        return xs.stream().mapToInt(Integer::intValue).average().orElse(0);
    }

    private static double redondear(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
