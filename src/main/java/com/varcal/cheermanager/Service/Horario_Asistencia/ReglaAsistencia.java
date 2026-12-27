package com.varcal.cheermanager.Service.Horario_Asistencia;

/**
 * Regla unica de asistencia para todo el sistema (perfil, portal, dashboards, metricas y analisis):
 * asistio = Presente o Tarde; Justificado no entra al denominador (ni suma ni resta); Ausente cuenta en contra.
 * Un deportista esta en riesgo con menos de UMBRAL_RIESGO % y al menos MIN_SESIONES sesiones que cuenten.
 */
public final class ReglaAsistencia {

    public static final double UMBRAL_RIESGO = 70.0;
    public static final int MIN_SESIONES = 3;

    private ReglaAsistencia() {
    }

    public static boolean asistio(String estado) {
        return "Presente".equalsIgnoreCase(estado) || "Tarde".equalsIgnoreCase(estado);
    }

    public static boolean justificado(String estado) {
        return "Justificado".equalsIgnoreCase(estado);
    }

    /** true si el registro entra al denominador del porcentaje. */
    public static boolean cuenta(String estado) {
        return !justificado(estado);
    }

    public static boolean enRiesgo(long asistio, long contados) {
        return contados >= MIN_SESIONES && asistio * 100.0 < UMBRAL_RIESGO * contados;
    }
}
