package com.varcal.cheermanager.Service.Perfil;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

/**
 * Perfil 360 del deportista: estado, facturacion, asistencia y evolucion tecnica en una sola respuesta.
 * Solo lectura y sin tablas nuevas: todo se calcula con los servicios y repositorios que ya existen.
 *
 * Tiene dos puertas:
 *  - {@link #paraClub}: personal del club. Cada seccion llega null si el rol no tiene el permiso de esa seccion;
 *    la evolucion incluye la posicion en el ranking de habilidades aprendidas (C12).
 *  - {@link #paraPortal}: deportista o acudiente (el PortalService ya valido que el deportista sea suyo).
 *    La facturacion solo la ve el acudiente o el deportista mayor de edad, y NUNCA hay comparaciones con otros atletas.
 */
@Service
@Transactional(readOnly = true)
public class PerfilDeportistaService {

    public static final int MAYORIA_EDAD = 18;
    static final int MESES_HISTORIA = 6;
    static final int DIAS_AVISO_DOCUMENTOS = 30;
    static final int MAX_FILAS = 5;
    static final int MAX_PUNTOS_EVOLUCION = 12;

    // ---------- Respuesta ----------

    /** Cada seccion salvo estado puede ser null (sin permiso o no aplica); notaFacturacion explica por que no hay facturacion en el portal. */
    public record Perfil(DatosEstado estado, DatosFacturacion facturacion, DatosAsistencia asistencia,
            DatosEvolucion evolucion, String notaFacturacion) {
    }

    /** tipo: CERTIFICADO_MEDICO | EPS | SEGURO | LICENCIA; estado: VIGENTE | POR_VENCER | VENCIDO | SIN_REGISTRO. */
    public record Vencimiento(String tipo, String estado, LocalDate fechaVencimiento, Integer diasRestantes,
            String entidad) {
    }

    public record DatosEstado(Integer deportistaId, String nombre, String estado, String nivel, List<String> grupos,
            String planPago, String planMensualidad, LocalDate fechaRegistro, Integer antiguedadMeses, Integer edad,
            List<Vencimiento> vencimientos) {
    }

    public record FacturaPendiente(Integer id, String numero, String concepto, String descripcion,
            LocalDate fechaVencimiento, BigDecimal saldo, String estadoCuenta, Long diasMora) {
    }

    public record PagoReciente(Integer id, LocalDate fecha, String numeroFactura, String metodo, BigDecimal monto,
            String estado) {
    }

    /** ultimosPagos es null si el rol no tiene ver_pago. */
    public record DatosFacturacion(BigDecimal saldoPendiente, int facturasEnMora, BigDecimal montoEnMora,
            LocalDate proximoVencimiento, List<FacturaPendiente> pendientes, List<PagoReciente> ultimosPagos) {
    }

    /** mes: "yyyy-MM". porcentaje es null si ese mes no tuvo sesiones. */
    public record MesAsistencia(String mes, int presentes, int total, Integer porcentaje) {
    }

    public record DatosAsistencia(Integer porcentajeMes, int presentesMes, int totalMes, Integer porcentaje90d,
            int presentes90d, int total90d, int tardes90d, int ausentes90d, int rachaActual,
            List<MesAsistencia> meses) {
    }

    public record PuntoEvolucion(LocalDate fecha, double promedio) {
    }

    public record PromedioCategoria(String categoria, double promedio, int evaluaciones) {
    }

    public record AvanceNivel(String nivel, long totalCatalogo, long evaluadas, long dominadas, int porcentaje) {
    }

    public record ResumenHabilidades(int dominadas, int enDesarrollo, int evaluadas, long totalCatalogo,
            String nivelEnCurso, Integer avanceNivelEnCurso, List<AvanceNivel> porNivel, int aprendidasAnio) {
    }

    public record AprendidasMes(String mes, int cantidad) {
    }

    /** Solo para el personal del club. posicion es null si aun no aprendio ninguna habilidad en el anio. */
    public record Posicion(int anio, int aprendidas, Integer posicion, int deportistasConAprendizaje) {
    }

    public record DatosEvolucion(Double promedioGeneral, int evaluaciones, List<PuntoEvolucion> serie,
            List<PromedioCategoria> porCategoria, ResumenHabilidades habilidades, List<AprendidasMes> aprendidasPorMes,
            Posicion posicion) {
    }

    private record Acceso(boolean facturacion, boolean pagos, boolean asistencia, boolean evolucion,
            boolean ranking) {
    }

    // ---------- Dependencias ----------

    private final DeportistaRepository deportistas;
    private final PerfilEstadoService estado;
    private final PerfilFacturacionService facturacion;
    private final PerfilAsistenciaService asistencia;
    private final PerfilEvolucionService evolucion;

    public PerfilDeportistaService(DeportistaRepository deportistas, PerfilEstadoService estado,
            PerfilFacturacionService facturacion, PerfilAsistenciaService asistencia,
            PerfilEvolucionService evolucion) {
        this.deportistas = deportistas;
        this.estado = estado;
        this.facturacion = facturacion;
        this.asistencia = asistencia;
        this.evolucion = evolucion;
    }

    // Punto de extension (las pruebas lo reemplazan).

    protected LocalDate hoy() {
        return com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
    }

    // ---------- Puertas ----------

    /** Personal del club: el controlador ya exigio ver_deportista; cada seccion pide ademas su permiso. */
    public Perfil paraClub(Integer deportistaId, Set<String> permisos) {
        Deportista d = deportistas.findById(deportistaId)
                .orElseThrow(() -> new IllegalArgumentException("Deportista no encontrado"));
        boolean verEvaluaciones = permisos.contains("ver_evaluaciones") || permisos.contains("ver_evaluacion");
        Acceso acceso = new Acceso(permisos.contains("ver_factura"), permisos.contains("ver_pago"),
                permisos.contains("ver_asistencia"), verEvaluaciones, permisos.contains("ver_evaluaciones"));
        return construir(d, acceso, null);
    }

    /** Portal: el deportista ya fue validado como del usuario (o de su acudiente) por el PortalService. */
    public Perfil paraPortal(Deportista d, boolean usuarioEsAcudiente) {
        boolean factura = puedeVerFacturacion(usuarioEsAcudiente, d.getPersona().getFechaNacimiento(), hoy());
        Acceso acceso = new Acceso(factura, factura, true, true, false);
        return construir(d, acceso,
                factura ? null : "La facturación la consulta el acudiente (o el deportista cuando cumpla " + MAYORIA_EDAD
                        + " años).");
    }

    /**
     * Regla de negocio: la facturacion la ve el acudiente y el deportista mayor de edad. Sin fecha de nacimiento
     * se trata como menor (ante la duda, no se muestra).
     */
    public static boolean puedeVerFacturacion(boolean usuarioEsAcudiente, LocalDate nacimiento, LocalDate hoy) {
        if (usuarioEsAcudiente) {
            return true;
        }
        return nacimiento != null && Period.between(nacimiento, hoy).getYears() >= MAYORIA_EDAD;
    }

    private Perfil construir(Deportista d, Acceso a, String notaFacturacion) {
        LocalDate hoy = hoy();
        return new Perfil(estado.estado(d, hoy), a.facturacion() ? facturacion.facturacion(d, a.pagos(), hoy) : null,
                a.asistencia() ? asistencia.asistencia(d, hoy) : null,
                a.evolucion() ? evolucion.evolucion(d, hoy, a.ranking()) : null, notaFacturacion);
    }

}
