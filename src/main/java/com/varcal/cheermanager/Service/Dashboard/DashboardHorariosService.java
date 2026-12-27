package com.varcal.cheermanager.Service.Dashboard;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.varcal.cheermanager.DTO.Dashboard.ResumenHorariosDTO;
import com.varcal.cheermanager.DTO.Dashboard.ResumenHorariosDTO.AsistenciaPorGrupoDTO;
import com.varcal.cheermanager.DTO.Dashboard.ResumenHorariosDTO.DeportistaEnRiesgoDTO;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.Horario_Asistencia.ReglaAsistencia;
import com.varcal.cheermanager.repository.Horario_Asistencia.AsistenciaRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

@Service
public class DashboardHorariosService {

    // "Presente" es el nombre literal esperado en la tabla estados_asistencia
    // — mismo supuesto que ya usa el resto del sistema (ej. % de asistencia
    // individual) — si el estado se renombra algún día, esto se rompe en
    // silencio.

    @Autowired
    private AsistenciaRepository asistenciaRepository;

    @Autowired
    private GrupoEntrenamientoRepository grupoEntrenamientoRepository;

    @Autowired
    private DeportistaRepository deportistaRepository;

    /** Asistio / cuentan (Justificado fuera) acumulados por clave, segun la regla unica de asistencia. */
    private static final class Conteo {
        long asistio;
        long cuentan;

        void sumar(String estado, long n) {
            if (ReglaAsistencia.cuenta(estado)) {
                cuentan += n;
                if (ReglaAsistencia.asistio(estado)) asistio += n;
            }
        }
    }

    private static Map<Integer, Conteo> acumular(List<Object[]> filas) {
        Map<Integer, Conteo> mapa = new HashMap<>();
        for (Object[] f : filas) {
            mapa.computeIfAbsent((Integer) f[0], k -> new Conteo()).sumar((String) f[1], ((Number) f[2]).longValue());
        }
        return mapa;
    }

    // Dos consultas agregadas en total (por grupo y por deportista) en vez de una o tres por cada grupo/deportista.
    public ResumenHorariosDTO obtenerResumen(int diasAnalizados) {
        LocalDate hasta = com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
        LocalDate desde = hasta.minusDays(diasAnalizados);

        Map<Integer, Conteo> porGrupo = acumular(asistenciaRepository.conteoPorGrupoYEstado(desde, hasta));
        Map<Integer, Conteo> porDeportista = acumular(asistenciaRepository.conteoPorDeportistaYEstado(desde, hasta));

        ResumenHorariosDTO resumen = new ResumenHorariosDTO();
        resumen.setDiasAnalizados(diasAnalizados);
        resumen.setAsistenciaPorGrupo(calcularAsistenciaPorGrupo(porGrupo));
        resumen.setDeportistasEnRiesgo(calcularDeportistasEnRiesgo(porDeportista));

        long totalGeneral = porDeportista.values().stream().mapToLong(c -> c.cuentan).sum();
        long presentesGeneral = porDeportista.values().stream().mapToLong(c -> c.asistio).sum();
        resumen.setPorcentajeAsistenciaGeneral(totalGeneral > 0 ? redondear(presentesGeneral * 100.0 / totalGeneral) : null);

        return resumen;
    }

    private List<AsistenciaPorGrupoDTO> calcularAsistenciaPorGrupo(Map<Integer, Conteo> porGrupo) {
        List<AsistenciaPorGrupoDTO> resultado = new ArrayList<>();

        for (GrupoEntrenamiento grupo : grupoEntrenamientoRepository.findAll()) {
            Conteo c = porGrupo.get(grupo.getId());
            long total = c == null ? 0 : c.cuentan;
            long presentes = c == null ? 0 : c.asistio;

            AsistenciaPorGrupoDTO dto = new AsistenciaPorGrupoDTO();
            dto.setGrupoId(grupo.getId());
            dto.setNombreGrupo(grupo.getNombre());
            dto.setTotalRegistros(total);
            dto.setPresentes(presentes);
            dto.setPorcentaje(total > 0 ? redondear(presentes * 100.0 / total) : null);
            resultado.add(dto);
        }

        // Grupos sin ningún registro en el rango no aportan nada al
        // dashboard — se omiten en vez de mostrarlos en 0%, que sería
        // engañoso (no es que no asistieron, es que no hay dato).
        resultado.removeIf(g -> g.getTotalRegistros() == 0);
        resultado.sort(Comparator.comparing(AsistenciaPorGrupoDTO::getNombreGrupo));
        return resultado;
    }

    // Un deportista con datos de persona incompletos no tumba el dashboard: se muestra como "(sin datos de persona)".
    private List<DeportistaEnRiesgoDTO> calcularDeportistasEnRiesgo(Map<Integer, Conteo> porDeportista) {
        List<DeportistaEnRiesgoDTO> enRiesgo = new ArrayList<>();
        if (porDeportista.isEmpty()) {
            return enRiesgo;
        }

        for (Deportista d : deportistaRepository.findByFiltros(null, null, null)) {
            Conteo c = porDeportista.get(d.getId());
            if (c == null || !ReglaAsistencia.enRiesgo(c.asistio, c.cuentan)) {
                continue;
            }
            DeportistaEnRiesgoDTO item = new DeportistaEnRiesgoDTO();
            item.setDeportistaId(d.getId());
            item.setNombreCompleto(
                    d.getPersona() != null
                            ? d.getPersona().getNombre() + " " + d.getPersona().getApellidos()
                            : "(sin datos de persona)");
            item.setPorcentaje(redondear(c.asistio * 100.0 / c.cuentan));
            enRiesgo.add(item);
        }

        enRiesgo.sort(Comparator.comparing(DeportistaEnRiesgoDTO::getPorcentaje));
        return enRiesgo;
    }

    private double redondear(double valor) {
        return Math.round(valor * 100.0) / 100.0; // 2 decimales
    }
}
