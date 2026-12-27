package com.varcal.cheermanager.Service.Evaluaciones.Rutina;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.varcal.cheermanager.DTO.Evaluaciones.Rutina.EvaluacionRutinaDTO.DeduccionRutinaDTO;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.EvaluacionRutinaDeduccion;
import com.varcal.cheermanager.Models.Evaluaciones.Rutina.NivelCompetencia;

/**
 * Cierre de una evaluacion de rutina: convierte la suma bruta de la rubrica en el puntaje con que se compara.
 *
 * - Niveles Prep/Elite: porcentaje = bruto / maximo del nivel; final = porcentaje - deducciones (sobre 100), minimo 0.
 * - Niveles con banda (Novice, tienen umbrales): el puntaje es el bruto y se clasifica por % del maximo;
 *   no admiten deducciones.
 * - Nivel sin puntaje maximo: no hay cierre (todo null) y tampoco admite deducciones.
 */
public final class CierreRutina {

    static final Set<String> TIPOS = Set.of("CAIDA", "SEGURIDAD", "TIEMPO", "OTRA");
    private static final BigDecimal CIEN = new BigDecimal("100");

    public record Cierre(BigDecimal puntajeMaximo, BigDecimal porcentaje, BigDecimal deduccionesTotal,
            BigDecimal puntajeFinal, String banda, List<EvaluacionRutinaDeduccion> deducciones) {
    }

    private CierreRutina() {
    }

    public static boolean tieneBanda(NivelCompetencia nivel) {
        return nivel.getUmbralSuperior() != null;
    }

    public static Cierre calcular(BigDecimal bruto, NivelCompetencia nivel, List<DeduccionRutinaDTO> deducciones) {
        boolean hayDeducciones = deducciones != null && !deducciones.isEmpty();
        BigDecimal maximo = nivel.getPuntajeMaximo();

        if (maximo == null || maximo.signum() <= 0) {
            if (hayDeducciones) {
                throw new IllegalArgumentException("El nivel " + nivel.getNombre()
                        + " no tiene puntaje maximo configurado: no admite deducciones.");
            }
            return new Cierre(null, null, null, null, null, List.of());
        }

        BigDecimal porcentaje = bruto.multiply(CIEN).divide(maximo, 2, RoundingMode.HALF_UP);

        if (tieneBanda(nivel)) {
            if (hayDeducciones) {
                throw new IllegalArgumentException("El nivel " + nivel.getNombre()
                        + " se clasifica por banda y no admite deducciones.");
            }
            return new Cierre(maximo, porcentaje, BigDecimal.ZERO, bruto.setScale(2, RoundingMode.HALF_UP),
                    banda(porcentaje, nivel), List.of());
        }

        List<EvaluacionRutinaDeduccion> filas = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        if (hayDeducciones) {
            for (DeduccionRutinaDTO d : deducciones) {
                String tipo = d.getTipo() == null ? "" : d.getTipo().trim().toUpperCase();
                if (!TIPOS.contains(tipo)) {
                    throw new IllegalArgumentException("Tipo de deduccion no valido: " + d.getTipo()
                            + ". Usa CAIDA, SEGURIDAD, TIEMPO u OTRA.");
                }
                EvaluacionRutinaDeduccion f = new EvaluacionRutinaDeduccion();
                f.setTipo(tipo);
                f.setDescripcion(d.getDescripcion() == null || d.getDescripcion().isBlank() ? null : d.getDescripcion().trim());
                f.setCantidad(d.getCantidad());
                f.setPuntosUnitarios(d.getPuntosUnitarios().setScale(2, RoundingMode.HALF_UP));
                f.setTotal(f.getPuntosUnitarios().multiply(BigDecimal.valueOf(d.getCantidad())));
                total = total.add(f.getTotal());
                filas.add(f);
            }
        }
        BigDecimal fin = porcentaje.subtract(total).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return new Cierre(maximo, porcentaje, total.setScale(2, RoundingMode.HALF_UP), fin, null, filas);
    }

    private static String banda(BigDecimal porcentaje, NivelCompetencia nivel) {
        if (porcentaje.compareTo(nivel.getUmbralSuperior()) >= 0) {
            return "Superior";
        }
        if (nivel.getUmbralExcelente() != null && porcentaje.compareTo(nivel.getUmbralExcelente()) >= 0) {
            return "Excelente";
        }
        return "Competente";
    }
}
