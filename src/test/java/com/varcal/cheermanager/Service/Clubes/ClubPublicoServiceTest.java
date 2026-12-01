package com.varcal.cheermanager.Service.Clubes;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Models.Clubes.Club;
import com.varcal.cheermanager.Models.Clubes.EstadoSuscripcion;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;
import com.varcal.cheermanager.repository.Horario_Asistencia.HorarioEntrenamientoRepository;
import com.varcal.cheermanager.repository.Horario_Asistencia.SedeRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Unete: el directorio publico solo muestra los clubes que lo aprobaron (opt-in), y cada club lo decide por si mismo. */
class ClubPublicoServiceTest {

    ClubRepository clubes;
    ClubPublicoService servicio;

    @BeforeEach
    void setUp() {
        clubes = mock(ClubRepository.class);
        servicio = new ClubPublicoService();
        Fakes.inyectar(servicio, "clubes", clubes);
        // Sin grupos, horarios ni sedes: Mockito devuelve listas vacias y la ficha sale vacia.
        Fakes.inyectar(servicio, "grupos", mock(GrupoEntrenamientoRepository.class));
        Fakes.inyectar(servicio, "horarios", mock(HorarioEntrenamientoRepository.class));
        Fakes.inyectar(servicio, "sedes", mock(SedeRepository.class));
    }

    @AfterEach
    void limpiar() {
        TenantContext.clear();
    }

    private static Club club(int id, String slug, boolean visible) {
        Club c = new Club();
        c.setId(id);
        c.setNombre("Club " + slug);
        c.setSlug(slug);
        c.setVisibleEnUnete(visible);
        return c;
    }

    @Test
    void unClubNuevoNoApareceHastaQueLoApruebe() {
        assertFalse(new Club().getVisibleEnUnete());
    }

    @Test
    void elDirectorioSoloListaClubesActivosVisiblesYQueNoSeanLaPlataforma() {
        Club aprobado = club(10, "aprobado", true);
        Club sinAprobar = club(11, "sin-aprobar", false);
        Club inactivo = club(12, "inactivo", true);
        inactivo.setActivo(false);
        Club cancelado = club(13, "cancelado", true);
        cancelado.setEstadoSuscripcion(EstadoSuscripcion.CANCELADA);
        Club plataforma = club(Club.PLATAFORMA_ID, "plataforma", true);
        when(clubes.findAll()).thenReturn(List.of(aprobado, sinAprobar, inactivo, cancelado, plataforma));

        List<String> slugs = servicio.directorio().stream().map(ClubPublicoService.ResumenClub::slug).toList();

        assertEquals(List.of("aprobado"), slugs);
    }

    @Test
    void lasFichasSoloSeVenSiElClubLoAprobo() {
        when(clubes.findBySlug("abierto")).thenReturn(Optional.of(club(10, "abierto", true)));
        when(clubes.findBySlug("cerrado")).thenReturn(Optional.of(club(11, "cerrado", false)));

        assertTrue(servicio.porSlug("abierto").isPresent());
        assertTrue(servicio.porSlug("ABIERTO").isPresent(), "el slug no distingue mayusculas");
        assertTrue(servicio.porSlug("cerrado").isEmpty(), "un club que no lo aprobo no se ve ni por enlace directo");
        assertTrue(servicio.porSlug("no-existe").isEmpty());
        assertTrue(servicio.porSlug(null).isEmpty());
    }

    @Test
    void elClubActivaYRetiraSuAparicion() {
        Club c = club(20, "mi-club", false);
        when(clubes.findById(20)).thenReturn(Optional.of(c));

        TenantContext.runAs(20, () -> {
            assertFalse(servicio.estaVisible());
            assertTrue(servicio.configurarVisibilidad(true));
            assertTrue(servicio.estaVisible());
            assertFalse(servicio.configurarVisibilidad(false));
            assertFalse(servicio.estaVisible());
        });
        verify(clubes, times(2)).save(c);
    }

    @Test
    void retirarseSurteEfectoEnElDirectorioDeInmediato() {
        Club c = club(20, "mi-club", true);
        when(clubes.findAll()).thenReturn(List.of(c));
        when(clubes.findById(20)).thenReturn(Optional.of(c));
        assertEquals(1, servicio.directorio().size());

        TenantContext.runAs(20, () -> {
            servicio.configurarVisibilidad(false);
        });

        assertTrue(servicio.directorio().isEmpty());
    }

    @Test
    void sinClubEnElContextoNoSePuedeConfigurar() {
        assertThrows(IllegalStateException.class, () -> servicio.configurarVisibilidad(true));
    }

    @Test
    void siElClubNoExisteSeRechaza() {
        when(clubes.findById(99)).thenReturn(Optional.empty());
        TenantContext.runAs(99, () -> {
            assertThrows(IllegalArgumentException.class, () -> servicio.configurarVisibilidad(true));
        });
    }
}
