package com.varcal.cheermanager.Service.Persona;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.EntrenadorRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;

/**
 * Distingue a la gente del club (deportista, entrenador o con usuario, aunque este retirado o desactivado) de las
 * fichas de persona sin ningun vinculo, como las que crea una venta a un comprador externo. Todo se consulta dentro
 * del club de la peticion.
 */
@Service
public class VinculosPersonaService {

    private final PersonaRepository personaRepository;
    private final DeportistaRepository deportistaRepository;
    private final EntrenadorRepository entrenadorRepository;
    private final UserRepository userRepository;

    public VinculosPersonaService(PersonaRepository personaRepository, DeportistaRepository deportistaRepository,
            EntrenadorRepository entrenadorRepository, UserRepository userRepository) {
        this.personaRepository = personaRepository;
        this.deportistaRepository = deportistaRepository;
        this.entrenadorRepository = entrenadorRepository;
        this.userRepository = userRepository;
    }

    /** El documento sin espacios, puntos ni comas ("1.117.500" es "1117500"); null si no queda nada. */
    public static String normalizarDocumento(String documento) {
        if (documento == null) {
            return null;
        }
        String d = documento.replaceAll("[\\s.,]", "");
        return d.isEmpty() ? null : d;
    }

    /** Persona con ese documento: primero tal como se escribio y, si no, sin espacios, puntos ni comas. */
    public Optional<Persona> porDocumento(String documento) {
        String normal = normalizarDocumento(documento);
        if (normal == null) {
            return Optional.empty();
        }
        String escrito = documento.trim();
        Optional<Persona> exacta = personaRepository.findByNumeroDocumento(escrito);
        if (exacta.isPresent() || normal.equals(escrito)) {
            return exacta;
        }
        return personaRepository.findByNumeroDocumento(normal);
    }

    public boolean esDelClub(Persona persona) {
        return deportistaRepository.findByPersonaId(persona.getId()).isPresent()
                || entrenadorRepository.existsByPersonaId(persona.getId())
                || userRepository.contarPorPersona(persona.getId(), TenantContext.require()) > 0;
    }

    /** La ficha sin vinculo que ya tiene ese documento, que se puede aprovechar al inscribir un deportista. */
    public Optional<Persona> sinVinculo(String documento) {
        return porDocumento(documento).filter(p -> !esDelClub(p));
    }
}
