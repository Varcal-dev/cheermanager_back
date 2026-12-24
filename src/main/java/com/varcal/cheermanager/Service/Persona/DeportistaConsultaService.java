package com.varcal.cheermanager.Service.Persona;

import com.varcal.cheermanager.DTO.Persona.DeportistaPerfilCompletoDTO;
import com.varcal.cheermanager.DTO.Persona.DeportistaVistaDTO;
import com.varcal.cheermanager.DTO.Persona.HistorialDeportistaEstadoDTO;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Auth.Usuario;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.HistorialDeportistaEstado;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.repository.Auth.UserRepository;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Org_dep.NivelRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaAcudienteRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.HistorialDeportistaEstadoRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Consultas del deportista: listados, busqueda, perfil completo e historiales de estado (solo lectura).
 * (Antes vivian en PersonaService, junto al alta, la modificacion y la baja.)
 */
@Service
public class DeportistaConsultaService {

    @Autowired
    private DeportistaRepository deportistaRepository;

    @Autowired
    private NivelRepository nivelRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private HistorialDeportistaEstadoRepository historialDeportistaEstadoRepository;

    @Autowired
    private DeportistaPerteneceGrupoRepository deportistaPerteneceGrupoRepository;

    @Autowired
    private DeportistaAcudienteRepository deportistaAcudienteRepository;

    // Método para listar todos los deportistas
    public List<Deportista> listarDeportistas() {
        return deportistaRepository.findAll();
    }

    // Método para listar deportistas con detalles
    /**
     * Busqueda ligera por nombre y apellidos (paleta de comandos). Menos de 2 letras devuelve vacio; el tope es 20.
     * Reemplaza descargar el listado completo en cada busqueda.
     */
    @Transactional(readOnly = true)
    public List<com.varcal.cheermanager.DTO.Persona.DeportistaBusquedaDTO> buscarDeportistas(String q, int limite) {
        String texto = q == null ? "" : q.trim();
        if (texto.length() < 2) {
            return List.of();
        }
        int max = Math.min(Math.max(limite, 1), 20);
        List<Deportista> encontrados = deportistaRepository.buscarPorNombre(texto,
                org.springframework.data.domain.PageRequest.of(0, max));
        if (encontrados.isEmpty()) {
            return List.of();
        }
        // Los niveles son un catalogo pequeno del club: se resuelven por id sin un JOIN adicional.
        java.util.Map<Integer, String> niveles = nivelRepository.findAll().stream()
                .collect(Collectors.toMap(n -> n.getId(), n -> n.getNombre(), (a, b) -> a));
        return encontrados.stream()
                .map(d -> new com.varcal.cheermanager.DTO.Persona.DeportistaBusquedaDTO(
                        d.getId(), d.getPersona().getId(), d.getPersona().getNombre(), d.getPersona().getApellidos(),
                        d.getNivelActualId() == null ? null : niveles.get(d.getNivelActualId())))
                .collect(Collectors.toList());
    }

    /** Lista minima (id, persona, nombre, apellidos) de todos los deportistas, para llenar selectores. */
    @Transactional(readOnly = true)
    public List<com.varcal.cheermanager.DTO.Persona.DeportistaOpcionDTO> listarDeportistasOpciones() {
        return deportistaRepository.listarParaOpciones().stream()
                .map(d -> new com.varcal.cheermanager.DTO.Persona.DeportistaOpcionDTO(
                        d.getId(), d.getPersona().getId(), d.getPersona().getNombre(), d.getPersona().getApellidos()))
                .collect(Collectors.toList());
    }

    public List<DeportistaVistaDTO> listarDeportistasConDetalles() {
        List<Object[]> resultados = deportistaRepository.obtenerDeportistasConDetalles();

        // Mapear los resultados al DTO
        List<DeportistaVistaDTO> lista = resultados.stream().map(obj -> {
            DeportistaVistaDTO dto = new DeportistaVistaDTO();
            dto.setDeportistaId((Integer) obj[0]);
            dto.setPersonaId((Integer) obj[1]);
            dto.setNombre((String) obj[2]);
            dto.setApellidos((String) obj[3]);
            dto.setDireccion((String) obj[4]);
            dto.setTelefono((String) obj[5]);

            // Convertir java.sql.Date a java.time.LocalDate
            dto.setFechaNacimiento(obj[6] != null ? ((java.sql.Date) obj[6]).toLocalDate() : null);
            dto.setGeneroId((Integer) obj[7]);
            dto.setGenero((String) obj[8]);

            // Nuevos campos: altura y peso
            dto.setAltura(obj[9] != null ? ((Number) obj[9]).floatValue() : null);
            dto.setPeso(obj[10] != null ? ((Number) obj[10]).floatValue() : null);

            dto.setFechaRegistro(obj[11] != null ? ((java.sql.Date) obj[11]).toLocalDate() : null);
            dto.setContactoEmergencia((String) obj[12]);
            dto.setEstadoId((Integer) obj[13]);
            dto.setEstadoNombre((String) obj[14]);
            dto.setNivelActualId((Integer) obj[15]);
            dto.setNivelNombre((String) obj[16]);
            dto.setConvenioId((Integer) obj[17]);
            dto.setConvenioNombre((String) obj[18]);
            dto.setVersion(obj[19] != null ? ((Number) obj[19]).intValue() : null);
            dto.setPersonaVersion(obj[20] != null ? ((Number) obj[20]).intValue() : null);
            dto.setNumeroDocumento((String) obj[21]);
            dto.setTipoDocumento((String) obj[22]);
            return dto;
        }).collect(Collectors.toList());
        completarGruposYAcudientes(lista);
        return lista;
    }

    /**
     * Agrega a cada fila los grupos vigentes y si tiene acudiente, con dos consultas para todo el club
     * (sin una consulta por deportista).
     */
    private void completarGruposYAcudientes(List<DeportistaVistaDTO> lista) {
        if (lista.isEmpty()) {
            return;
        }
        java.util.Map<Integer, List<String>> gruposPorDeportista = new java.util.HashMap<>();
        for (Object[] fila : deportistaPerteneceGrupoRepository.gruposVigentesPorDeportista()) {
            gruposPorDeportista.computeIfAbsent((Integer) fila[0], k -> new java.util.ArrayList<>())
                    .add((String) fila[1]);
        }
        java.util.Set<Integer> conAcudiente = new java.util.HashSet<>(
                deportistaAcudienteRepository.idsDeportistasConAcudiente());
        for (DeportistaVistaDTO dto : lista) {
            List<String> g = gruposPorDeportista.getOrDefault(dto.getDeportistaId(), List.of());
            g = new java.util.ArrayList<>(g);
            java.util.Collections.sort(g);
            dto.setGrupos(g);
            dto.setTieneAcudiente(conAcudiente.contains(dto.getDeportistaId()));
        }
    }

    // Método para listar deportistas con filtros (estado, nivel, grupo)
    public List<DeportistaVistaDTO> listarDeportistasConFiltros(Integer estadoId, Integer nivelId, Integer grupoId) {
        List<Deportista> deportistas = deportistaRepository.findByFiltros(estadoId, nivelId, grupoId);

        if (deportistas.isEmpty()) {
            return List.of();
        }

        // Mapear entidades a DTOs
        List<DeportistaVistaDTO> lista = deportistas.stream().map(deportista -> {
            DeportistaVistaDTO dto = new DeportistaVistaDTO();
            Persona persona = deportista.getPersona();

            dto.setDeportistaId(deportista.getId());
            dto.setPersonaId(persona.getId());
            dto.setNombre(persona.getNombre());
            dto.setApellidos(persona.getApellidos());
            dto.setNumeroDocumento(persona.getNumeroDocumento());
            dto.setTipoDocumento(persona.getTipoDocumento());
            dto.setDireccion(persona.getDireccion());
            dto.setTelefono(persona.getTelefono());
            dto.setFechaNacimiento(persona.getFechaNacimiento());
            dto.setGeneroId(persona.getGeneroId());
            dto.setAltura(deportista.getAltura() != null ? deportista.getAltura().floatValue() : null);
            dto.setPeso(deportista.getPeso() != null ? deportista.getPeso().floatValue() : null);
            dto.setFechaRegistro(deportista.getFechaRegistro());
            dto.setContactoEmergencia(deportista.getContactoEmergencia());

            if (deportista.getEstado() != null) {
                dto.setEstadoId(deportista.getEstado().getId());
                dto.setEstadoNombre(deportista.getEstado().getEstado());
            }

            dto.setNivelActualId(deportista.getNivelActualId());
            dto.setConvenioId(deportista.getConvenioId());
            dto.setVersion(deportista.getVersion());
            dto.setPersonaVersion(persona.getVersion());

            return dto;
        }).collect(Collectors.toList());
        completarGruposYAcudientes(lista);
        return lista;
    }

    // Método para obtener el perfil completo del deportista
    public DeportistaPerfilCompletoDTO obtenerPerfilCompleto(Integer deportistaId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        DeportistaPerfilCompletoDTO perfil = new DeportistaPerfilCompletoDTO();
        Persona persona = deportista.getPersona();

        // Datos personales
        perfil.setDeportistaId(deportista.getId());
        perfil.setPersonaId(persona.getId());
        perfil.setNombre(persona.getNombre());
        perfil.setApellidos(persona.getApellidos());
        perfil.setDireccion(persona.getDireccion());
        perfil.setTelefono(persona.getTelefono());
        perfil.setFechaNacimiento(persona.getFechaNacimiento());
        perfil.setGeneroId(persona.getGeneroId());

        // Datos deportivos
        perfil.setAltura(deportista.getAltura() != null ? deportista.getAltura().floatValue() : null);
        perfil.setPeso(deportista.getPeso() != null ? deportista.getPeso().floatValue() : null);
        perfil.setFechaRegistro(deportista.getFechaRegistro());
        perfil.setContactoEmergencia(deportista.getContactoEmergencia());

        if (deportista.getEstado() != null) {
            perfil.setEstadoId(deportista.getEstado().getId());
            perfil.setEstadoNombre(deportista.getEstado().getEstado());
        }

        perfil.setNivelActualId(deportista.getNivelActualId());
        perfil.setConvenioId(deportista.getConvenioId());

        // Información del usuario vinculado
        Usuario usuario = userRepository.findByPersona(persona).orElse(null);
        if (usuario != null) {
            perfil.setUsuarioId(usuario.getId());
            perfil.setUsername(usuario.getUsername());
            perfil.setEmail(usuario.getEmail());
            perfil.setUsuarioActivo(usuario.getActivo());
            perfil.setUltimoAcceso(usuario.getUltimoAcceso());

            // Roles del usuario
            List<String> roleNames = usuario.getRoles() != null ? usuario.getRoles().stream()
                    .map(Rol::getNombre)
                    .collect(Collectors.toList()) : List.of();
            perfil.setRoles(roleNames);

            // Permisos del usuario
            List<String> permisos = usuario.getRoles() != null ? usuario.getRoles().stream()
                    .flatMap(rol -> rol.getPermisos() != null ? rol.getPermisos().stream()
                            : java.util.stream.Stream.empty())
                    .map(p -> p.getNombre())
                    .distinct()
                    .collect(Collectors.toList()) : List.of();
            perfil.setPermisos(permisos);
        }

        return perfil;
    }

    // Método para obtener el historial de cambios de estado de un deportista
    public List<HistorialDeportistaEstadoDTO> obtenerHistorialEstadoDeportista(Integer deportistaId) {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        List<HistorialDeportistaEstado> historial = historialDeportistaEstadoRepository
                .findByDeportistaIdOrderByFechaCambioDesc(deportistaId);

        return historial.stream().map(h -> {
            HistorialDeportistaEstadoDTO dto = new HistorialDeportistaEstadoDTO();
            dto.setId(h.getId());
            dto.setDeportistaId(h.getDeportista().getId());
            dto.setNombreDeportista(h.getDeportista().getPersona().getNombre());
            dto.setApellidosDeportista(h.getDeportista().getPersona().getApellidos());

            if (h.getEstadoAnterior() != null) {
                dto.setEstadoAnteriorId(h.getEstadoAnterior().getId());
                dto.setEstadoAnteriorNombre(h.getEstadoAnterior().getEstado());
            }

            dto.setEstadoNuevoId(h.getEstadoNuevo().getId());
            dto.setEstadoNuevoNombre(h.getEstadoNuevo().getEstado());
            dto.setFechaCambio(h.getFechaCambio());
            dto.setUsuarioId(h.getUsuarioId());

            if (h.getUsuarioId() != null) {
                java.util.Optional<Usuario> usuario = userRepository.findById(h.getUsuarioId().longValue());
                if (usuario.isPresent()) {
                    dto.setUsuarioUsername(usuario.get().getUsername());
                }
            }

            dto.setMotivoCambio(h.getMotivoCambio());
            return dto;
        }).collect(Collectors.toList());
    }

    // Método para obtener todo el historial de cambios de estado
    public List<HistorialDeportistaEstadoDTO> obtenerHistorialEstadoGlobal() {
        List<HistorialDeportistaEstado> historial = historialDeportistaEstadoRepository
                .findAllByOrderByFechaCambioDesc();

        return historial.stream().map(h -> {
            HistorialDeportistaEstadoDTO dto = new HistorialDeportistaEstadoDTO();
            dto.setId(h.getId());
            dto.setDeportistaId(h.getDeportista().getId());
            dto.setNombreDeportista(h.getDeportista().getPersona().getNombre());
            dto.setApellidosDeportista(h.getDeportista().getPersona().getApellidos());

            if (h.getEstadoAnterior() != null) {
                dto.setEstadoAnteriorId(h.getEstadoAnterior().getId());
                dto.setEstadoAnteriorNombre(h.getEstadoAnterior().getEstado());
            }

            dto.setEstadoNuevoId(h.getEstadoNuevo().getId());
            dto.setEstadoNuevoNombre(h.getEstadoNuevo().getEstado());
            dto.setFechaCambio(h.getFechaCambio());
            dto.setUsuarioId(h.getUsuarioId());

            if (h.getUsuarioId() != null) {
                java.util.Optional<Usuario> usuario = userRepository.findById(h.getUsuarioId().longValue());
                if (usuario.isPresent()) {
                    dto.setUsuarioUsername(usuario.get().getUsername());
                }
            }

            dto.setMotivoCambio(h.getMotivoCambio());
            return dto;
        }).collect(Collectors.toList());
    }
}
