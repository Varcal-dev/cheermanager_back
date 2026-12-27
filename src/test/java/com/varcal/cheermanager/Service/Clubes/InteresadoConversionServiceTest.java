package com.varcal.cheermanager.Service.Clubes;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.varcal.cheermanager.DTO.Persona.DeportistaDTO;
import com.varcal.cheermanager.Models.Clubes.Interesado;
import com.varcal.cheermanager.Models.Personas.Acudiente;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Models.Personas.EstadoPersona;
import com.varcal.cheermanager.Service.Clubes.InteresadoConversionService.Conversion;
import com.varcal.cheermanager.Service.Persona.AcudienteService;
import com.varcal.cheermanager.Service.Persona.PersonaService;
import com.varcal.cheermanager.repository.Clubes.InteresadoRepository;
import com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository;

class InteresadoConversionServiceTest {

    final InteresadoRepository repo = mock(InteresadoRepository.class);
    final PersonaService personas = mock(PersonaService.class);
    final AcudienteService acudientes = mock(AcudienteService.class);
    final EstadoPersonaRepository estados = mock(EstadoPersonaRepository.class);
    final InteresadoConversionService s = new InteresadoConversionService(repo, personas, acudientes, estados) {
        @Override protected LocalDate hoy() { return LocalDate.of(2026, 12, 27); }
    };

    Interesado interesado(LocalDate nacimiento) {
        Interesado i = new Interesado();
        i.setId(1);
        i.setEstado(Interesado.Estado.ASISTIO);
        i.setDeportistaNombre("Sofia Camila Rojas Diaz");
        i.setDeportistaNacimiento(nacimiento);
        i.setContactoNombre("Maria Lopez Perez");
        i.setContactoCorreo("maria@x.com");
        i.setContactoTelefono("3001234567");
        i.setFechaCreacion(LocalDateTime.now());
        when(repo.findById(1)).thenReturn(Optional.of(i));
        EstadoPersona activo = new EstadoPersona();
        activo.setId(1);
        when(estados.findByEstado("Activo")).thenReturn(Optional.of(activo));
        Deportista d = new Deportista();
        d.setId(77);
        when(personas.registrarDeportista(any())).thenReturn(d);
        Acudiente a = new Acudiente();
        a.setId(5);
        when(acudientes.crear(any())).thenReturn(a);
        return i;
    }

    @Test
    void convierteAUnMenorConSuAcudientePrincipal() {
        Interesado i = interesado(LocalDate.of(2014, 5, 20));
        var r = s.convertir(1, new Conversion(null, null, "TI", "1.117.500", 2, null, "Madre", null));

        ArgumentCaptor<DeportistaDTO> dto = ArgumentCaptor.forClass(DeportistaDTO.class);
        verify(personas).registrarDeportista(dto.capture());
        assertEquals("Sofia Camila", dto.getValue().getNombre());
        assertEquals("Rojas Diaz", dto.getValue().getApellidos());
        assertEquals(LocalDate.of(2014, 5, 20), dto.getValue().getFechaNacimiento());
        verify(acudientes).vincular(eq(77), any());
        assertTrue(r.acudienteVinculado());
        assertEquals(Interesado.Estado.INSCRITO, i.getEstado());
        assertEquals(77, i.getDeportistaId());
    }

    @Test
    void unAdultoNoGeneraAcudiente() {
        interesado(LocalDate.of(2000, 1, 1));
        var r = s.convertir(1, new Conversion(null, null, "CC", "123456", 2, null, null, null));
        assertFalse(r.acudienteVinculado());
        verify(acudientes, never()).crear(any());
    }

    @Test
    void noSeConvierteDosVecesNiSinDocumentoNiSinApellidos() {
        Interesado i = interesado(LocalDate.of(2014, 5, 20));
        assertThrows(IllegalArgumentException.class, () -> s.convertir(1, new Conversion(null, null, null, null, 2, null, null, null)));
        i.setDeportistaNombre("Sofia");
        assertThrows(IllegalArgumentException.class, () -> s.convertir(1, new Conversion(null, null, "TI", "1", 2, null, null, null)));
        i.setDeportistaNombre("Sofia Rojas");
        i.setDeportistaId(9);
        var e = assertThrows(IllegalArgumentException.class, () -> s.convertir(1, new Conversion(null, null, "TI", "1", 2, null, null, null)));
        assertTrue(e.getMessage().contains("ya fue convertido"));
        verify(personas, never()).registrarDeportista(any());
    }

    @Test
    void partirNombres() {
        assertArrayEquals(new String[] { "Sofia Camila", "Rojas Diaz" }, InteresadoConversionService.partir("Sofia Camila Rojas Diaz", null, null));
        assertArrayEquals(new String[] { "Ana", "Gomez" }, InteresadoConversionService.partir("Ana Gomez", null, null));
        assertArrayEquals(new String[] { "Ana", "Gomez" }, InteresadoConversionService.partir("x", "Ana", "Gomez"));
    }
}
