package com.varcal.cheermanager.Service.Persona;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Historiales.HistorialMedico;
import com.varcal.cheermanager.Models.Legal.Anonimizacion;
import com.varcal.cheermanager.Models.Personas.Acudiente;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.DeportistaAcudiente;
import com.varcal.cheermanager.Models.Inventario.Venta;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.repository.Inventario.VentaRepository;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Financiero.FacturaRepository;
import com.varcal.cheermanager.repository.Financiero.PagoRepository;
import com.varcal.cheermanager.repository.Historiales.HistorialMedicoRepository;
import com.varcal.cheermanager.repository.Legal.AnonimizacionRepository;
import com.varcal.cheermanager.repository.Personas.AcudienteRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaAcudienteRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.security.AutorizacionCache;

/**
 * L7: supresion de datos personales de un titular SIN romper la contabilidad (Ley 1581, art. 8 literal e).
 * IRREVERSIBLE. Se reemplazan los datos que identifican a la persona por valores neutros, se borra su historial
 * medico y se desactiva su acceso; las facturas, pagos, asistencias y evaluaciones se CONSERVAN (ya no apuntan a
 * una persona identificable: el nombre ahora dice "Titular anonimizado"). Las facturas y pagos se guardan por
 * deber legal contable (confirmar el plazo con el contador).
 *
 * Reglas: solo deportistas en estado "Retirado"; no se permite si hay facturas con saldo pendiente; no se puede
 * anonimizar a uno mismo; exige motivo y la palabra de confirmacion. Los acudientes vinculados SOLO a este
 * deportista tambien se anonimizan (los que tienen otro deportista a cargo se dejan intactos).
 *
 * Las tablas satelite (contactos, lesiones, documentos, solicitudes, accesos, auditoria) las limpia
 * AnonimizacionRestosService; la foto se borra del disco. Fuera de alcance: textos libres de otras tablas
 * (observaciones) y copias de seguridad existentes (se renuevan con su rotacion).
 */
@Service
public class AnonimizacionService {

    public static final String PALABRA_CONFIRMACION = "ANONIMIZAR";
    static final String NOMBRE_ANONIMO = "Titular anonimizado";

    public record Solicitud(String motivo, String confirmacion) {
    }

    public record Resultado(Integer personaId, int registrosMedicosEliminados, int acudientesAnonimizados,
            boolean accesoDesactivado) {
        public Integer getPersonaId() { return personaId; }
        public int getRegistrosMedicosEliminados() { return registrosMedicosEliminados; }
        public int getAcudientesAnonimizados() { return acudientesAnonimizados; }
        public boolean isAccesoDesactivado() { return accesoDesactivado; }
    }

    private final PersonaRepository personaRepository;
    private final DeportistaRepository deportistaRepository;
    private final UserRepository userRepository;
    private final AcudienteRepository acudienteRepository;
    private final DeportistaAcudienteRepository vinculoRepository;
    private final HistorialMedicoRepository historialRepository;
    private final FacturaRepository facturaRepository;
    private final PagoRepository pagoRepository;
    private final AnonimizacionRepository anonimizacionRepository;
    private final VentaRepository ventaRepository;

    public AnonimizacionService(PersonaRepository personaRepository, DeportistaRepository deportistaRepository,
            UserRepository userRepository, AcudienteRepository acudienteRepository,
            DeportistaAcudienteRepository vinculoRepository, HistorialMedicoRepository historialRepository,
            FacturaRepository facturaRepository, PagoRepository pagoRepository,
            AnonimizacionRepository anonimizacionRepository, VentaRepository ventaRepository) {
        this.personaRepository = personaRepository;
        this.deportistaRepository = deportistaRepository;
        this.userRepository = userRepository;
        this.acudienteRepository = acudienteRepository;
        this.vinculoRepository = vinculoRepository;
        this.historialRepository = historialRepository;
        this.facturaRepository = facturaRepository;
        this.pagoRepository = pagoRepository;
        this.anonimizacionRepository = anonimizacionRepository;
        this.ventaRepository = ventaRepository;
    }

    // Opcionales (las pruebas arman el servicio a mano): limpieza de tablas satelite y borrado de la foto del disco.
    private AnonimizacionRestosService restos;
    private FotoDeportistaService fotos;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRestos(AnonimizacionRestosService restos) {
        this.restos = restos;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setFotos(FotoDeportistaService fotos) {
        this.fotos = fotos;
    }

    @Transactional
    public Resultado anonimizar(Integer personaId, Solicitud req, Integer usuarioEjecutorId) {
        if (req == null || req.motivo() == null || req.motivo().trim().length() < 5) {
            throw new IllegalArgumentException("Indica el motivo (mínimo 5 caracteres), por ejemplo el número de la solicitud del titular.");
        }
        if (!PALABRA_CONFIRMACION.equals(req.confirmacion() == null ? null : req.confirmacion().trim())) {
            throw new IllegalArgumentException("Para confirmar escribe " + PALABRA_CONFIRMACION
                    + ". Esta acción es irreversible.");
        }
        Persona p = personaRepository.findById(personaId)
                .orElseThrow(() -> new IllegalArgumentException("Persona no encontrada"));
        if (NOMBRE_ANONIMO.equals(p.getNombre())) {
            throw new IllegalStateException("Esta persona ya fue anonimizada.");
        }
        Usuario ejecutor = userRepository.findById(usuarioEjecutorId.longValue()).orElse(null);
        if (ejecutor != null && ejecutor.getPersona() != null && ejecutor.getPersona().getId().equals(personaId)) {
            throw new IllegalStateException("No puedes anonimizar tu propia persona.");
        }
        Deportista d = deportistaRepository.findByPersonaId(personaId).orElseThrow(() -> new IllegalStateException(
                "Solo se anonimizan deportistas. Para otras personas, consulta con el soporte."));
        if (d.getEstado() == null || !"Retirado".equals(d.getEstado().getEstado())) {
            throw new IllegalStateException("Primero retira al deportista: solo se anonimizan deportistas en estado Retirado.");
        }
        exigirSinSaldoPendiente(personaId);

        // Huellas del titular, reunidas ANTES de neutralizarlas: sirven para encontrarlo en otras tablas.
        java.util.Set<Integer> usuarioIds = new java.util.HashSet<>();
        java.util.Set<Integer> acudienteIds = new java.util.HashSet<>();
        java.util.Set<String> correos = new java.util.HashSet<>();
        java.util.Set<String> telefonos = new java.util.HashSet<>();
        java.util.Set<String> documentos = new java.util.HashSet<>();
        if (p.getTelefono() != null) {
            telefonos.add(p.getTelefono());
        }
        userRepository.findByPersona(p).ifPresent(u -> {
            usuarioIds.add(u.getId());
            if (u.getEmail() != null) {
                correos.add(u.getEmail());
            }
        });

        // 1) Persona
        p.setNombre(NOMBRE_ANONIMO);
        p.setApellidos("#" + p.getId());
        p.setNumeroDocumento("ANON-" + p.getId());
        p.setDireccion(null);
        p.setTelefono(null);
        if (p.getFechaNacimiento() != null) {
            p.setFechaNacimiento(LocalDate.of(p.getFechaNacimiento().getYear(), 1, 1)); // se conserva solo el año
        }
        personaRepository.save(p);

        // Compras de tienda hechas como externo (antes de inscribirse): guardan su nombre y contacto aparte.
        for (Venta venta : ventaRepository.findByPersonaIdOrderByFechaDesc(personaId)) {
            if (venta.getNombreCompradorExterno() != null) {
                venta.setNombreCompradorExterno(NOMBRE_ANONIMO + " #" + p.getId());
                venta.setContactoCompradorExterno(null);
                ventaRepository.save(venta);
            }
        }

        // La foto se borra del disco ANTES de vaciar la referencia (despues ya no se sabria cual era).
        if (fotos != null) {
            try {
                fotos.eliminarFotoDeportista(d.getId());
            } catch (Exception e) {
                // la foto puede no existir; no debe impedir la anonimizacion
            }
        }

        // 2) Ficha deportiva
        d.setContactoEmergencia(null);
        d.setFotoPerfil(null);
        d.setPeso(null);
        d.setAltura(null);
        deportistaRepository.save(d);

        // 3) Historial medico (dato sensible): se borra
        List<HistorialMedico> medico = historialRepository.findByPersonaId(personaId, Pageable.unpaged()).getContent();
        int eliminados = medico.size();
        if (eliminados > 0) {
            historialRepository.deleteAll(medico);
        }

        // 4) Acceso (usuario del deportista)
        boolean acceso = userRepository.findByPersona(p).map(u -> {
            desactivar(u);
            userRepository.save(u);
            AutorizacionCache.olvidarUsuario(u.getId());
            return true;
        }).orElse(false);

        // 5) Acudientes vinculados solo a este deportista
        int acudientes = 0;
        for (DeportistaAcudiente v : vinculoRepository.findByDeportistaId(d.getId())) {
            Acudiente a = v.getAcudiente();
            List<Deportista> aCargo = vinculoRepository.deportistasDeAcudiente(a.getId());
            boolean soloEste = aCargo.stream().allMatch(x -> x.getId().equals(d.getId()));
            if (soloEste && !"Acudiente anonimizado".equals(a.getNombre())) {
                acudienteIds.add(a.getId());
                if (a.getNumeroDocumento() != null) {
                    documentos.add(a.getNumeroDocumento());
                }
                if (a.getEmail() != null) {
                    correos.add(a.getEmail());
                }
                if (a.getTelefono() != null) {
                    telefonos.add(a.getTelefono());
                }
                if (a.getUsuarioId() != null) {
                    usuarioIds.add(a.getUsuarioId());
                    userRepository.findById(a.getUsuarioId().longValue()).ifPresent(u -> {
                        if (u.getEmail() != null) {
                            correos.add(u.getEmail());
                        }
                    });
                }
                a.setNombre("Acudiente anonimizado");
                a.setApellidos("#" + a.getId());
                a.setNumeroDocumento("ANON-A" + a.getId());
                a.setTelefono(null);
                a.setEmail(null);
                a.setDireccion(null);
                acudienteRepository.save(a);
                if (a.getUsuarioId() != null) {
                    userRepository.findById(a.getUsuarioId().longValue()).ifPresent(u -> {
                        desactivar(u);
                        userRepository.save(u);
                        AutorizacionCache.olvidarUsuario(u.getId());
                    });
                }
                acudientes++;
            }
        }

        // 5b) Tablas satelite (contactos, lesiones, documentos, solicitudes, accesos, auditoria...)
        if (restos != null) {
            restos.limpiar(new AnonimizacionRestosService.Huellas(com.varcal.cheermanager.Tenant.TenantContext.get(),
                    personaId, d.getId(), usuarioIds, acudienteIds, correos, telefonos, documentos));
        }

        // 6) Constancia (sin datos personales)
        Anonimizacion c = new Anonimizacion();
        c.setPersonaId(personaId);
        c.setUsuarioId(usuarioEjecutorId);
        c.setFecha(LocalDateTime.now());
        String motivo = req.motivo().trim();
        c.setMotivo(motivo.length() > 300 ? motivo.substring(0, 300) : motivo);
        anonimizacionRepository.save(c);

        return new Resultado(personaId, eliminados, acudientes, acceso);
    }

    /** Sin deuda: el club necesita el nombre para cobrar. Factura anulada no cuenta. */
    private void exigirSinSaldoPendiente(Integer personaId) {
        List<Factura> vigentes = facturaRepository.findByPersonaIdOrderByFechaEmisionDesc(personaId).stream()
                .filter(f -> !Boolean.TRUE.equals(f.getAnulada())).toList();
        if (vigentes.isEmpty()) {
            return;
        }
        Map<Integer, BigDecimal> pagado = pagoRepository.pagadoPorFacturas(vigentes.stream().map(Factura::getId).toList());
        long conSaldo = vigentes.stream()
                .filter(f -> f.getTotal().subtract(pagado.getOrDefault(f.getId(), BigDecimal.ZERO)).signum() > 0).count();
        if (conSaldo > 0) {
            throw new IllegalStateException("No se puede anonimizar: tiene " + conSaldo
                    + " factura(s) con saldo pendiente. Cóbralas o anúlalas primero.");
        }
    }

    private static void desactivar(Usuario u) {
        u.setActivo(false);
        u.setBloqueado(true);
        u.setEmail("anonimizado-" + u.getId() + "-" + System.nanoTime() + "@anonimizado.invalid");
        u.setUsername("anonimizado-" + u.getId());
        u.setPasswordHash("!"); // no es un hash valido: nadie puede iniciar sesion
        u.setTokenResetPassword(null);
        u.setTokenResetPasswordExpiracion(null);
    }
}
