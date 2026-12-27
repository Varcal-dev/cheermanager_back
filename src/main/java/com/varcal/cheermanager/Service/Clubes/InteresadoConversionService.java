package com.varcal.cheermanager.Service.Clubes;

import java.time.LocalDate;
import java.time.Period;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.Models.Clubes.Interesado;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.Service.Persona.AcudienteService;
import com.varcal.cheermanager.Service.Persona.PersonaService;
import com.varcal.cheermanager.repository.Clubes.InteresadoRepository;
import com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository;

/**
 * E10: convierte un interesado en deportista sin reteclear los datos del menor. Reutiliza el alta normal
 * (cupo del plan, documento unico, normalizacion) y deja al contacto como acudiente principal si es menor de edad.
 * Todo o nada: si algo falla no queda ni el deportista ni el interesado marcado.
 */
@Service
public class InteresadoConversionService {

    /** Lo que el formulario publico no pide y el club completa al convertir. */
    public record Conversion(String nombre, String apellidos, String tipoDocumento, String numeroDocumento,
            Integer generoId, Integer nivelActualId, String parentesco, String acudienteApellidos) {
    }

    public record Resultado(Integer interesadoId, Integer deportistaId, boolean acudienteVinculado) {
    }

    private final InteresadoRepository interesados;
    private final PersonaService personas;
    private final AcudienteService acudientes;
    private final EstadoPersonaRepository estados;

    public InteresadoConversionService(InteresadoRepository interesados, PersonaService personas,
            AcudienteService acudientes, EstadoPersonaRepository estados) {
        this.interesados = interesados;
        this.personas = personas;
        this.acudientes = acudientes;
        this.estados = estados;
    }

    protected LocalDate hoy() {
        return SuscripcionService.hoy();
    }

    @Transactional
    public Resultado convertir(Integer interesadoId, Conversion c) {
        Interesado i = interesados.findById(interesadoId)
                .orElseThrow(() -> new IllegalArgumentException("Interesado no encontrado"));
        if (c == null) throw new IllegalArgumentException("Faltan los datos para crear al deportista");
        if (i.getDeportistaId() != null || i.getEstado() == Interesado.Estado.INSCRITO) {
            throw new IllegalArgumentException("Este interesado ya fue convertido en deportista");
        }
        if (i.getEstado() == Interesado.Estado.DESCARTADO) {
            throw new IllegalArgumentException("El interesado esta descartado: reactivalo antes de inscribirlo");
        }
        if (c.generoId() == null) throw new IllegalArgumentException("Elige el genero del deportista");
        if (vacio(c.tipoDocumento()) || vacio(c.numeroDocumento())) {
            throw new IllegalArgumentException("Indica el tipo y el numero de documento del deportista");
        }

        String[] nombre = partir(i.getDeportistaNombre(), c.nombre(), c.apellidos());
        if (nombre[1] == null) throw new IllegalArgumentException("Indica los apellidos del deportista");
        EstadoPersona activo = estados.findByEstado("Activo")
                .orElseThrow(() -> new IllegalStateException("No existe el estado Activo"));

        DeportistaDTO dto = new DeportistaDTO();
        dto.setNombre(nombre[0]);
        dto.setApellidos(nombre[1]);
        dto.setTipoDocumento(c.tipoDocumento().trim().toUpperCase());
        dto.setNumeroDocumento(c.numeroDocumento());
        dto.setFechaNacimiento(i.getDeportistaNacimiento());
        dto.setGeneroId(c.generoId());
        dto.setEstadoId(activo.getId());
        dto.setNivelActualId(c.nivelActualId());
        dto.setTelefono(i.getContactoTelefono());
        dto.setFechaRegistro(hoy());
        Deportista d = personas.registrarDeportista(dto);

        boolean menor = Period.between(i.getDeportistaNacimiento(), hoy()).getYears() < 18;
        if (menor) {
            String[] contacto = partir(i.getContactoNombre(), null, c.acudienteApellidos());
            if (contacto[1] == null) {
                throw new IllegalArgumentException("Es menor de edad: indica los apellidos del acudiente (" + i.getContactoNombre() + ")");
            }
            var acudiente = acudientes.crear(new AcudienteService.AcudienteRequest(contacto[0], contacto[1], null, null,
                    i.getContactoTelefono(), i.getContactoCorreo(), null));
            acudientes.vincular(d.getId(), new AcudienteService.VinculoRequest(acudiente.getId(),
                    vacio(c.parentesco()) ? "Otro" : c.parentesco().trim(), true, false));
        }

        i.setEstado(Interesado.Estado.INSCRITO);
        i.setDeportistaId(d.getId());
        i.setFechaActualizacion(java.time.LocalDateTime.now());
        interesados.save(i);
        return new Resultado(i.getId(), d.getId(), menor);
    }

    /** Si el club escribe nombre y apellidos se usan tal cual; si no, se parte el nombre completo a la mitad. */
    static String[] partir(String completo, String nombre, String apellidos) {
        if (!vacio(nombre) && !vacio(apellidos)) return new String[] { nombre.trim(), apellidos.trim() };
        if (!vacio(apellidos)) return new String[] { completo == null ? "" : completo.trim(), apellidos.trim() };
        String[] t = completo == null ? new String[0] : completo.trim().split("\\s+");
        if (t.length < 2) return new String[] { t.length == 1 ? t[0] : "", null };
        int corte = (t.length + 1) / 2;
        return new String[] { String.join(" ", java.util.Arrays.copyOfRange(t, 0, corte)),
                String.join(" ", java.util.Arrays.copyOfRange(t, corte, t.length)) };
    }

    private static boolean vacio(String s) {
        return s == null || s.isBlank();
    }
}
