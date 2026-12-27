package com.varcal.cheermanager.Service.Perfil;

import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.DatosAsistencia;
import com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.MesAsistencia;
import com.varcal.cheermanager.repository.Horario_Asistencia.AsistenciaRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.varcal.cheermanager.Service.Horario_Asistencia.ReglaAsistencia;
import static com.varcal.cheermanager.Service.Perfil.PerfilDeportistaService.MESES_HISTORIA;

/** Seccion "asistencia" del perfil 360: porcentaje del mes y de 90 dias, racha y historia mensual. */
@Service
@Transactional(readOnly = true)
public class PerfilAsistenciaService {

    private final AsistenciaRepository asistencias;

    public PerfilAsistenciaService(AsistenciaRepository asistencias) {
        this.asistencias = asistencias;
    }

    // ---------- Asistencia ----------

    /**
     * Porcentaje con la regla unica (ReglaAsistencia): asiste quien esta Presente o Tarde; Justificado no entra al denominador. La racha cuenta
     * sesiones seguidas a las que asistio (Presente o Tarde), de la mas reciente hacia atras; un "Justificado" ni suma
     * ni la rompe, un "Ausente" la corta.
     */
    DatosAsistencia asistencia(Deportista d, LocalDate hoy) {
        YearMonth actual = YearMonth.from(hoy);
        YearMonth primero = actual.minusMonths(MESES_HISTORIA - 1);
        Map<YearMonth, int[]> porMes = new LinkedHashMap<>();
        for (int i = 0; i < MESES_HISTORIA; i++) {
            porMes.put(primero.plusMonths(i), new int[2]);
        }
        LocalDate desde90 = hoy.minusDays(90);
        int presentes90 = 0, total90 = 0, tardes90 = 0, ausentes90 = 0, racha = 0;
        boolean rachaViva = true;
        for (var a : asistencias.findByDeportistaIdAndFechaBetweenOrderByFechaDesc(d.getId(), primero.atDay(1), hoy)) {
            String e = a.getEstadoAsistencia() == null ? null : a.getEstadoAsistencia().getEstado();
            boolean presente = ReglaAsistencia.asistio(e);
            boolean cuenta = ReglaAsistencia.cuenta(e);
            int[] mes = porMes.get(YearMonth.from(a.getFecha()));
            if (mes != null && cuenta) {
                mes[1]++;
                if (presente) {
                    mes[0]++;
                }
            }
            if (!a.getFecha().isBefore(desde90)) {
                if (cuenta) total90++;
                if (presente) presentes90++;
                if ("Tarde".equals(e)) tardes90++;
                if ("Ausente".equals(e)) ausentes90++;
            }
            if (rachaViva) {
                if (presente || "Tarde".equals(e)) {
                    racha++;
                } else if (!"Justificado".equals(e)) {
                    rachaViva = false;
                }
            }
        }
        List<MesAsistencia> meses = new ArrayList<>();
        porMes.forEach((ym, v) -> meses.add(new MesAsistencia(ym.toString(), v[0], v[1], pct(v[0], v[1]))));
        int[] delMes = porMes.get(actual);
        return new DatosAsistencia(pct(delMes[0], delMes[1]), delMes[0], delMes[1], pct(presentes90, total90),
                presentes90, total90, tardes90, ausentes90, racha, meses);
    }

    private static Integer pct(int parte, int total) {
        return total == 0 ? null : (int) Math.round(parte * 100.0 / total);
    }
}
