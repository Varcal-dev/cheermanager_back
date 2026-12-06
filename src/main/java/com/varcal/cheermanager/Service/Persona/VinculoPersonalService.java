package com.varcal.cheermanager.Service.Persona;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Funcionalidad.Auditoria;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Models.Personas.Entrenador;
import com.varcal.cheermanager.Models.Personas.VinculoPersonal;
import com.varcal.cheermanager.Service.Clubes.SuscripcionService;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.VinculoPersonalRepository;

/**
 * Vinculos del personal (F3 3.1): modalidad (laboral o prestacion de servicios), vigencia y valor pactado.
 *  - Un entrenador no puede tener dos vinculos vigentes a la vez (sin traslape de fechas); un cambio de tarifa es un
 *    vinculo nuevo y el anterior queda como historial.
 *  - Modalidad, desde, valor y unidad no se editan: corregirlos es anular y crear de nuevo (asi un valor pactado no se
 *    reescribe en silencio). Si se paga, el tercero debe ser EMPLEADO (laboral) o CONTRATISTA (prestacion de servicios).
 */
@Service
public class VinculoPersonalService {
    static final BigDecimal MAX_VALOR = new BigDecimal("9999999999999.99");
    private static final LocalDate SIN_FIN = LocalDate.of(9999, 12, 31);

    public record Solicitud(Integer entrenadorId, Integer terceroId, String modalidad, LocalDate vigenteDesde,
            LocalDate vigenteHasta, BigDecimal valor, String unidad, String descripcion, Boolean cerrarVigente) {
    }

    public record Cambio(Integer terceroId, boolean quitarTercero, LocalDate vigenteHasta, boolean quitarFin,
            String descripcion) {
    }

    public record Vinculo(Integer id, Integer entrenadorId, String entrenador, Integer terceroId, String tercero,
            String modalidad, LocalDate vigenteDesde, LocalDate vigenteHasta, BigDecimal valor, String unidad,
            String descripcion, boolean anulado, String estado) {
    }

    private final VinculoPersonalRepository repo;
    private final EntrenadorRepository entrenadores;
    private final TerceroRepository terceros;
    private final AuditoriaService auditoria;

    public VinculoPersonalService(VinculoPersonalRepository repo, EntrenadorRepository entrenadores,
            TerceroRepository terceros, AuditoriaService auditoria) {
        this.repo = repo;
        this.entrenadores = entrenadores;
        this.terceros = terceros;
        this.auditoria = auditoria;
    }

    protected LocalDate hoy() {
        return SuscripcionService.hoy();
    }

    @Transactional(readOnly = true)
    public List<Vinculo> listar(Integer entrenadorId) {
        List<VinculoPersonal> filas = entrenadorId == null ? repo.findAllByOrderByVigenteDesdeDesc()
                : repo.findByEntrenadorIdOrderByVigenteDesdeDesc(entrenadorId);
        Map<Integer, String> nombres = new HashMap<>();
        Map<Integer, String> nombresTercero = new HashMap<>();
        return filas.stream().map(v -> aVinculo(v, nombres, nombresTercero)).toList();
    }

    /** El vinculo vigente de un entrenador en una fecha (para pagar horas, 3.2); vacio si no tiene. */
    @Transactional(readOnly = true)
    public Optional<VinculoPersonal> vigente(Integer entrenadorId, LocalDate fecha) {
        return repo.findByEntrenadorIdOrderByVigenteDesdeDesc(entrenadorId).stream()
                .filter(v -> !Boolean.TRUE.equals(v.getAnulado()) && cubre(v, fecha)).findFirst();
    }

    @Transactional
    public Vinculo crear(Solicitud s) {
        Entrenador entrenador = s.entrenadorId() == null ? null : entrenadores.findById(s.entrenadorId()).orElse(null);
        if (entrenador == null) throw new IllegalArgumentException("Entrenador no encontrado");
        if (s.modalidad() == null || !VinculoPersonal.MODALIDADES.contains(s.modalidad())) {
            throw new IllegalArgumentException("Modalidad inválida: laboral o prestación de servicios");
        }
        if (s.unidad() == null || !VinculoPersonal.UNIDADES.contains(s.unidad())) {
            throw new IllegalArgumentException("Unidad inválida: hora, sesión o mes");
        }
        if (s.vigenteDesde() == null) throw new IllegalArgumentException("Indica desde cuándo rige el vínculo");
        validarFin(s.vigenteDesde(), s.vigenteHasta());
        if (s.valor() == null || s.valor().signum() <= 0) throw new IllegalArgumentException("El valor pactado debe ser mayor que cero");
        if (s.valor().compareTo(MAX_VALOR) > 0) throw new IllegalArgumentException("El valor pactado es demasiado grande");
        validarTercero(s.terceroId(), s.modalidad());
        String descripcion = limpiar(s.descripcion());

        VinculoPersonal nuevo = new VinculoPersonal();
        nuevo.setEntrenadorId(entrenador.getId());
        nuevo.setTerceroId(s.terceroId());
        nuevo.setModalidad(s.modalidad());
        nuevo.setVigenteDesde(s.vigenteDesde());
        nuevo.setVigenteHasta(s.vigenteHasta());
        nuevo.setValor(s.valor().setScale(2, java.math.RoundingMode.HALF_UP));
        nuevo.setUnidad(s.unidad());
        nuevo.setDescripcion(descripcion);

        List<VinculoPersonal> otros = repo.findByEntrenadorIdOrderByVigenteDesdeDesc(entrenador.getId()).stream()
                .filter(v -> !Boolean.TRUE.equals(v.getAnulado())).toList();
        if (Boolean.TRUE.equals(s.cerrarVigente())) {
            // Cambio de tarifa: el vinculo abierto que empezo antes termina el dia anterior al nuevo.
            for (VinculoPersonal v : otros) {
                if (v.getVigenteHasta() == null && v.getVigenteDesde().isBefore(s.vigenteDesde())) {
                    LocalDate antes = v.getVigenteHasta();
                    v.setVigenteHasta(s.vigenteDesde().minusDays(1));
                    repo.save(v);
                    auditoria.registrarEvento("vinculos_personal", Auditoria.AccionEnum.UPDATE, v.getId(),
                            "hasta " + antes, "hasta " + v.getVigenteHasta() + " (cambio de tarifa)");
                }
            }
        }
        for (VinculoPersonal v : otros) {
            if (seTraslapan(v.getVigenteDesde(), v.getVigenteHasta(), nuevo.getVigenteDesde(), nuevo.getVigenteHasta())) {
                throw new IllegalStateException("Ya hay un vínculo vigente en esas fechas (" + v.getVigenteDesde()
                        + (v.getVigenteHasta() == null ? " en adelante" : " a " + v.getVigenteHasta())
                        + "). Termínalo o usa «cambio de tarifa».");
            }
        }
        VinculoPersonal guardado = repo.save(nuevo);
        auditoria.registrarEvento("vinculos_personal", Auditoria.AccionEnum.INSERT, guardado.getId(), null,
                guardado.getModalidad() + " " + guardado.getValor().toPlainString() + "/" + guardado.getUnidad() + " desde "
                        + guardado.getVigenteDesde() + " entrenador " + guardado.getEntrenadorId());
        return aVinculo(guardado, new HashMap<>(), new HashMap<>());
    }

    /** Solo se cambian el tercero, la fecha de fin y la descripcion. */
    @Transactional
    public Vinculo cambiar(Integer id, Cambio c) {
        VinculoPersonal v = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Vínculo no encontrado"));
        if (Boolean.TRUE.equals(v.getAnulado())) throw new IllegalStateException("El vínculo está anulado");
        String antes = "tercero " + v.getTerceroId() + ", hasta " + v.getVigenteHasta();
        if (c.quitarTercero()) {
            v.setTerceroId(null);
        } else if (c.terceroId() != null) {
            validarTercero(c.terceroId(), v.getModalidad());
            v.setTerceroId(c.terceroId());
        }
        LocalDate fin = c.quitarFin() ? null : (c.vigenteHasta() != null ? c.vigenteHasta() : v.getVigenteHasta());
        validarFin(v.getVigenteDesde(), fin);
        for (VinculoPersonal otro : repo.findByEntrenadorIdOrderByVigenteDesdeDesc(v.getEntrenadorId())) {
            if (otro.getId().equals(v.getId()) || Boolean.TRUE.equals(otro.getAnulado())) continue;
            if (seTraslapan(otro.getVigenteDesde(), otro.getVigenteHasta(), v.getVigenteDesde(), fin)) {
                throw new IllegalStateException("La nueva fecha de fin se cruza con otro vínculo del mismo entrenador");
            }
        }
        v.setVigenteHasta(fin);
        if (c.descripcion() != null) v.setDescripcion(limpiar(c.descripcion()));
        VinculoPersonal guardado = repo.save(v);
        auditoria.registrarEvento("vinculos_personal", Auditoria.AccionEnum.UPDATE, id, antes,
                "tercero " + guardado.getTerceroId() + ", hasta " + guardado.getVigenteHasta());
        return aVinculo(guardado, new HashMap<>(), new HashMap<>());
    }

    @Transactional
    public Vinculo anular(Integer id) {
        VinculoPersonal v = repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Vínculo no encontrado"));
        if (Boolean.TRUE.equals(v.getAnulado())) throw new IllegalStateException("El vínculo ya está anulado");
        v.setAnulado(Boolean.TRUE);
        VinculoPersonal guardado = repo.save(v);
        auditoria.registrarEvento("vinculos_personal", Auditoria.AccionEnum.UPDATE, id, "vigente", "anulado");
        return aVinculo(guardado, new HashMap<>(), new HashMap<>());
    }

    // ---------------------------------------------------------------------------------------------------------------

    static boolean seTraslapan(LocalDate d1, LocalDate h1, LocalDate d2, LocalDate h2) {
        LocalDate f1 = h1 == null ? SIN_FIN : h1;
        LocalDate f2 = h2 == null ? SIN_FIN : h2;
        return !d1.isAfter(f2) && !d2.isAfter(f1);
    }

    private static boolean cubre(VinculoPersonal v, LocalDate fecha) {
        return !fecha.isBefore(v.getVigenteDesde()) && (v.getVigenteHasta() == null || !fecha.isAfter(v.getVigenteHasta()));
    }

    private static void validarFin(LocalDate desde, LocalDate hasta) {
        if (hasta != null && hasta.isBefore(desde)) throw new IllegalArgumentException("La fecha de fin no puede ser anterior al inicio");
    }

    private void validarTercero(Integer terceroId, String modalidad) {
        if (terceroId == null) return;
        Tercero t = terceros.findById(terceroId).orElseThrow(() -> new IllegalArgumentException("Tercero no encontrado"));
        if (!Boolean.TRUE.equals(t.getActivo())) throw new IllegalArgumentException("El tercero está inactivo");
        String esperada = "LABORAL".equals(modalidad) ? "EMPLEADO" : "CONTRATISTA";
        if (!esperada.equals(t.getClase())) {
            throw new IllegalArgumentException("Para " + ("LABORAL".equals(modalidad) ? "una relación laboral" : "una prestación de servicios")
                    + " el tercero debe ser de clase " + esperada);
        }
    }

    private static String limpiar(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        if (t.length() > 200) throw new IllegalArgumentException("La descripción no puede pasar de 200 caracteres");
        return t;
    }

    private Vinculo aVinculo(VinculoPersonal v, Map<Integer, String> nombres, Map<Integer, String> nombresTercero) {
        String entrenador = nombres.computeIfAbsent(v.getEntrenadorId(),
                id -> entrenadores.findById(id).map(e -> e.getPersona().getNombre() + " " + e.getPersona().getApellidos()).orElse("#" + id));
        String tercero = v.getTerceroId() == null ? null
                : nombresTercero.computeIfAbsent(v.getTerceroId(), id -> terceros.findById(id).map(Tercero::getNombre).orElse("#" + id));
        LocalDate hoy = hoy();
        String estado = Boolean.TRUE.equals(v.getAnulado()) ? "ANULADO"
                : v.getVigenteDesde().isAfter(hoy) ? "FUTURO"
                : (v.getVigenteHasta() != null && v.getVigenteHasta().isBefore(hoy)) ? "TERMINADO" : "VIGENTE";
        return new Vinculo(v.getId(), v.getEntrenadorId(), entrenador, v.getTerceroId(), tercero, v.getModalidad(), v.getVigenteDesde(),
                v.getVigenteHasta(), v.getValor(), v.getUnidad(), v.getDescripcion(), Boolean.TRUE.equals(v.getAnulado()), estado);
    }
}
