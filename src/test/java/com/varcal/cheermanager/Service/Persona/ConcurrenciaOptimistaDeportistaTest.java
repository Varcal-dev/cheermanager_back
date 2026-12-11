package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Service.Historiales.HistorialNivelDeportistaService;
import com.varcal.cheermanager.Tenant.ReferenciasClub;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository;
import com.varcal.cheermanager.repository.Personas.PersonaRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/**
 * B-1: concurrencia optimista en la edicion de un deportista.
 *
 * El formulario de edicion trabaja con una copia que leyo al abrirse. Si otro usuario guarda antes, el segundo guardado
 * pisaria su cambio (estado, nivel, convenio...). El formulario devuelve las versiones que leyo (deportista y persona):
 * si ya no coinciden el servicio lanza un conflicto (que el GlobalExceptionHandler traduce a 409) y no toca nada.
 * Un cliente que no envia versiones se comporta como antes.
 *
 * Sin base de datos: repositorios simulados. El incremento real de {@code @Version} y el esquema (columna version)
 * los cubre MySqlRealIT al arrancar con Flyway y Hibernate en modo validate.
 */
class ConcurrenciaOptimistaDeportistaTest {

    PersonaService servicio;
    PersonaRepository personas;
    DeportistaRepository deportistas;
    EstadoPersona activo;
    Deportista deportista;
    Persona persona;

    @BeforeEach
    void preparar() {
        TenantContext.set(2);
        activo = new EstadoPersona();
        activo.setId(1);
        activo.setEstado("Activo");

        personas = mock(PersonaRepository.class);
        deportistas = mock(DeportistaRepository.class);
        EstadoPersonaRepository estados = mock(EstadoPersonaRepository.class);
        when(estados.findById(1)).thenReturn(Optional.of(activo));
        when(personas.save(any(Persona.class))).thenAnswer(i -> i.getArgument(0));
        when(deportistas.save(any(Deportista.class))).thenAnswer(i -> i.getArgument(0));

        persona = new Persona();
        persona.setId(50);
        persona.setNombre("Ana");
        persona.setApellidos("Perez");
        persona.setVersion(4);
        deportista = new Deportista();
        deportista.setId(7);
        deportista.setPersona(persona);
        deportista.setEstado(activo);
        deportista.setVersion(2);
        when(deportistas.findById(7)).thenReturn(Optional.of(deportista));

        servicio = new PersonaService();
        Fakes.inyectar(servicio, "personaRepository", personas);
        Fakes.inyectar(servicio, "deportistaRepository", deportistas);
        Fakes.inyectar(servicio, "estadoPersonaRepository", estados);
        Fakes.inyectar(servicio, "referencias", mock(ReferenciasClub.class));
        Fakes.inyectar(servicio, "historialNivelDeportistaService", mock(HistorialNivelDeportistaService.class));
    }

    @AfterEach
    void limpiar() {
        TenantContext.clear();
    }

    /** DTO de edicion con otro nombre, para comprobar si se aplico o no. */
    static DeportistaDTO dto(Integer version, Integer personaVersion) {
        DeportistaDTO d = new DeportistaDTO();
        d.setNombre("Maria");
        d.setApellidos("Perez");
        d.setTipoDocumento("CC");
        d.setFechaNacimiento(LocalDate.of(2012, 3, 25));
        d.setGeneroId(1);
        d.setEstadoId(1);
        d.setVersion(version);
        d.setPersonaVersion(personaVersion);
        return d;
    }

    @Test
    void con_la_version_del_deportista_obsoleta_no_se_pisa_nada() {
        assertThrows(ObjectOptimisticLockingFailureException.class,
                () -> servicio.modificarDeportista(7, dto(1, 4)));

        assertEquals("Ana", persona.getNombre(), "no debe aplicar los cambios del formulario viejo");
        verify(personas, never()).save(any());
        verify(deportistas, never()).save(any());
    }

    @Test
    void con_la_version_de_la_persona_obsoleta_tampoco_se_pisa_nada() {
        assertThrows(ObjectOptimisticLockingFailureException.class,
                () -> servicio.modificarDeportista(7, dto(2, 3)));

        assertEquals("Ana", persona.getNombre());
        verify(personas, never()).save(any());
        verify(deportistas, never()).save(any());
    }

    @Test
    void con_las_versiones_vigentes_se_guarda() {
        servicio.modificarDeportista(7, dto(2, 4));

        assertEquals("Maria", persona.getNombre());
        verify(personas).save(persona);
        verify(deportistas).save(deportista);
    }

    @Test
    void un_cliente_que_no_envia_versiones_se_comporta_como_antes() {
        servicio.modificarDeportista(7, dto(null, null));

        assertEquals("Maria", persona.getNombre());
        verify(deportistas).save(deportista);
    }
}
