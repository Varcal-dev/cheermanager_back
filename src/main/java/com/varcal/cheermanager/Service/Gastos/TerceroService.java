package com.varcal.cheermanager.Service.Gastos;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.varcal.cheermanager.DTO.Comunes.PaginaDTO;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.Financiero.FacturacionConfigService;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;

/**
 * Terceros (F1 1.3): proveedores, contratistas, empleados u otros a quienes el club les paga. Una sola clase por
 * tercero; unico por documento dentro del club; nunca se borran, se desactivan. Datos personales: se guarda lo minimo.
 */
@Service
public class TerceroService {

    public record TerceroRequest(String clase, String tipoPersona, String tipoDocumento, String numeroDocumento,
                                 String dv, String nombre, Boolean factura, String email, String telefono,
                                 String notas, Integer personaId, Boolean activo) {
    }

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern TELEFONO = Pattern.compile("^[0-9+()\\- ]{3,30}$");
    private static final Pattern ALFANUM = Pattern.compile("^[A-Za-z0-9]{3,20}$");

    private final TerceroRepository terceros;
    private final PersonaRepository personas;

    public TerceroService(TerceroRepository terceros, PersonaRepository personas) {
        this.terceros = terceros;
        this.personas = personas;
    }

    @Transactional(readOnly = true)
    public PaginaDTO<Tercero> listar(String q, String clase, Boolean activo, int pagina, int tamano) {
        String texto = q == null ? "" : q.trim().toLowerCase();
        String c = clase == null ? "" : clase.trim().toUpperCase();
        if (!c.isEmpty() && !Tercero.CLASES.contains(c)) throw new IllegalArgumentException("Clase de tercero no válida");
        int size = Math.min(Math.max(tamano, 1), 100);
        return PaginaDTO.de(terceros.buscar(texto, c, activo, PageRequest.of(Math.max(pagina, 0), size)), l -> l);
    }

    @Transactional(readOnly = true)
    public Tercero obtener(Integer id) {
        return terceros.findById(id).orElseThrow(() -> new IllegalArgumentException("Tercero no encontrado"));
    }

    @Transactional
    public Tercero crear(TerceroRequest req) {
        Tercero t = new Tercero();
        aplicar(t, req);
        t.setActivo(req.activo() == null || req.activo());
        t.setCreadoEn(LocalDateTime.now());
        return terceros.save(t);
    }

    @Transactional
    public Tercero actualizar(Integer id, TerceroRequest req) {
        Tercero t = obtener(id);
        aplicar(t, req);
        if (req.activo() != null) t.setActivo(req.activo());
        return terceros.save(t);
    }

    private void aplicar(Tercero t, TerceroRequest req) {
        if (req == null) throw new IllegalArgumentException("Faltan los datos del tercero");
        String clase = mayus(req.clase());
        if (!Tercero.CLASES.contains(clase)) {
            throw new IllegalArgumentException("Clase no válida (proveedor, contratista, empleado u otro)");
        }
        String persona = mayus(req.tipoPersona());
        if (!Tercero.TIPOS_PERSONA.contains(persona)) {
            throw new IllegalArgumentException("Tipo de persona no válido (natural o jurídica)");
        }
        String tipoDoc = mayus(req.tipoDocumento());
        if (!Tercero.TIPOS_DOCUMENTO.contains(tipoDoc)) throw new IllegalArgumentException("Tipo de documento no válido");
        if ("JURIDICA".equals(persona) && !"NIT".equals(tipoDoc)) {
            throw new IllegalArgumentException("Una persona jurídica se identifica con NIT");
        }
        String numero = req.numeroDocumento() == null ? "" : req.numeroDocumento().trim();
        String dv = null;
        if ("NIT".equals(tipoDoc)) {
            numero = numero.replaceAll("[\\s.\\-]", "");
            if (!numero.matches("[0-9]{5,15}")) throw new IllegalArgumentException("El NIT debe tener entre 5 y 15 dígitos");
            String dvIndicado = req.dv() == null ? "" : req.dv().trim();
            String esperado = String.valueOf(FacturacionConfigService.calcularDv(numero));
            if (!dvIndicado.equals(esperado)) {
                throw new IllegalArgumentException("El dígito de verificación no corresponde al NIT (debería ser " + esperado + ")");
            }
            dv = esperado;
        } else if (!ALFANUM.matcher(numero).matches()) {
            throw new IllegalArgumentException("El número de documento debe tener entre 3 y 20 letras o números");
        }
        String nombre = req.nombre() == null ? "" : req.nombre().trim();
        if (nombre.length() < 3 || nombre.length() > 150) {
            throw new IllegalArgumentException("El nombre o razón social es obligatorio (entre 3 y 150 caracteres)");
        }
        var igual = terceros.findByTipoDocumentoAndNumeroDocumento(tipoDoc, numero);
        if (igual.isPresent() && !igual.get().getId().equals(t.getId())) {
            throw new IllegalArgumentException("Ya existe un tercero con ese documento: " + igual.get().getNombre());
        }
        String email = vacioANulo(req.email());
        if (email != null && (email.length() > 120 || !EMAIL.matcher(email).matches())) {
            throw new IllegalArgumentException("El correo no es válido");
        }
        String telefono = vacioANulo(req.telefono());
        if (telefono != null && !TELEFONO.matcher(telefono).matches()) {
            throw new IllegalArgumentException("El teléfono no es válido");
        }
        String notas = vacioANulo(req.notas());
        if (notas != null && notas.length() > 300) throw new IllegalArgumentException("Las notas admiten máximo 300 caracteres");
        if (req.personaId() != null && !personas.existsById(req.personaId())) {
            throw new IllegalArgumentException("La persona enlazada no existe en este club");
        }
        t.setClase(clase);
        t.setTipoPersona(persona);
        t.setTipoDocumento(tipoDoc);
        t.setNumeroDocumento(numero);
        t.setDv(dv);
        t.setNombre(nombre);
        t.setFactura(Boolean.TRUE.equals(req.factura()));
        t.setEmail(email);
        t.setTelefono(telefono);
        t.setNotas(notas);
        t.setPersonaId(req.personaId());
    }

    private static String mayus(String s) {
        return s == null ? "" : s.trim().toUpperCase();
    }

    private static String vacioANulo(String s) {
        String t = s == null ? "" : s.trim();
        return t.isEmpty() ? null : t;
    }
}
