package com.varcal.cheermanager.Service.Org_dep;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import com.varcal.cheermanager.DTO.Org_dep.CategoriaNivelEscrituraDTO;
import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.Division;
import com.varcal.cheermanager.Models.Org_dep.EstadoCategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.Nivel;
import com.varcal.cheermanager.repository.Org_dep.*;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Niveles, divisiones y categorias: nombres unicos, errores claros y bajas bloqueadas si estan en uso. */
class CatalogoEstructuraTest {

    NivelRepository niveles = mock(NivelRepository.class);
    DivisionRepository divisiones = mock(DivisionRepository.class);
    CategoriaNivelRepository categorias = mock(CategoriaNivelRepository.class);
    EstadoCategoriaNivelRepository estados = mock(EstadoCategoriaNivelRepository.class);
    GrupoEntrenamientoRepository grupos = mock(GrupoEntrenamientoRepository.class);
    DeportistaRepository deportistas = mock(DeportistaRepository.class);

    NivelService nivelService = new NivelService();
    DivisionService divisionService = new DivisionService();
    CategoriaNivelService categoriaService;

    Nivel nivel = nivel(1, "Elite 1");
    Division division = new Division();

    static Nivel nivel(int id, String nombre) {
        Nivel n = new Nivel();
        n.setId(id);
        n.setNombre(nombre);
        return n;
    }

    @BeforeEach
    void preparar() {
        Fakes.inyectar(nivelService, "nivelRepository", niveles);
        Fakes.inyectar(nivelService, "categoriaNivelRepository", categorias);
        Fakes.inyectar(nivelService, "deportistaRepository", deportistas);
        Fakes.inyectar(divisionService, "divisionRepository", divisiones);
        Fakes.inyectar(divisionService, "categoriaNivelRepository", categorias);
        categoriaService = new CategoriaNivelService(categorias, niveles, divisiones, estados, grupos);
        division.setId(2);
        division.setNombre("Open");
        when(niveles.findById(1)).thenReturn(Optional.of(nivel));
        when(divisiones.findById(2)).thenReturn(Optional.of(division));
        EstadoCategoriaNivel activa = new EstadoCategoriaNivel();
        activa.setNombre("Activa");
        EstadoCategoriaNivel inactiva = new EstadoCategoriaNivel();
        inactiva.setNombre("Inactiva");
        when(estados.findAll()).thenReturn(List.of(activa, inactiva));
        when(niveles.save(any(Nivel.class))).thenAnswer(i -> i.getArgument(0));
        when(categorias.save(any(CategoriaNivel.class))).thenAnswer(i -> i.getArgument(0));
    }

    private CategoriaNivelEscrituraDTO dto(String nombre) {
        CategoriaNivelEscrituraDTO d = new CategoriaNivelEscrituraDTO();
        d.setNombre(nombre);
        d.setNivelId(1);
        d.setDivisionId(2);
        return d;
    }

    @Test
    void nivelNuevoSinNombreOConNombreRepetidoSeRechazaConMensaje() {
        assertThrows(IllegalArgumentException.class, () -> nivelService.crearNivel(nivel(0, "  ")));
        when(niveles.existsByNombreIgnoreCase("Elite 1")).thenReturn(true);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> nivelService.crearNivel(nivel(0, " Elite 1 ")));
        assertTrue(e.getMessage().contains("Ya existe"));
        verify(niveles, never()).save(any(Nivel.class));
    }

    @Test
    void eliminarUnNivelEnUsoDaUnMensajeClaroYUnoInexistenteEs404() {
        when(categorias.existsByNivelId(1)).thenReturn(true);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> nivelService.eliminarNivel(1));
        assertTrue(e.getMessage().contains("tiene categorías"));

        when(categorias.existsByNivelId(1)).thenReturn(false);
        when(deportistas.existsByNivelActualId(1)).thenReturn(true);
        assertTrue(assertThrows(IllegalStateException.class, () -> nivelService.eliminarNivel(1)).getMessage().contains("deportistas"));

        when(deportistas.existsByNivelActualId(1)).thenReturn(false);
        nivelService.eliminarNivel(1);
        verify(niveles).delete(nivel);

        when(niveles.findById(99)).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> nivelService.eliminarNivel(99)).getStatusCode().value());
    }

    @Test
    void actualizarNivelNoPermiteElNombreDeOtro() {
        when(niveles.existsByNombreIgnoreCaseAndIdNot("Prep", 1)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> nivelService.actualizarNivel(1, nivel(1, "Prep")));
    }

    @Test
    void divisionConCategoriasNoSeElimina() {
        when(categorias.existsByDivisionId(2)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> divisionService.eliminar(2));
        verify(divisiones, never()).deleteById(any());
    }

    @Test
    void crearCategoriaLaDejaActivaYValidaRangosYDuplicados() {
        CategoriaNivel c = categoriaService.crear(dto(" Open Small "));
        assertEquals("Open Small", c.getNombre());
        assertEquals("Activa", c.getEstadoCategoriaNivel().getNombre());

        CategoriaNivelEscrituraDTO malo = dto("X");
        malo.setAñoNacimientoMin(2012);
        malo.setAñoNacimientoMax(2008);
        assertThrows(IllegalArgumentException.class, () -> categoriaService.crear(malo));
        CategoriaNivelEscrituraDTO cant = dto("Y");
        cant.setCantidadMin(10);
        cant.setCantidadMax(5);
        assertThrows(IllegalArgumentException.class, () -> categoriaService.crear(cant));

        when(categorias.existsByNivelIdAndDivisionIdAndNombreIgnoreCase(1, 2, "Open Small")).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> categoriaService.crear(dto("Open Small")));
    }

    @Test
    void categoriaConGruposNoSeEliminaPeroSePuedeInactivar() {
        CategoriaNivel c = new CategoriaNivel();
        c.setId(5);
        c.setNombre("Open Small");
        EstadoCategoriaNivel act = new EstadoCategoriaNivel();
        act.setNombre("Activa");
        c.setEstadoCategoriaNivel(act);
        when(categorias.findById(5)).thenReturn(Optional.of(c));
        when(grupos.existsByCategoriaNivelId(5)).thenReturn(true);
        assertTrue(assertThrows(IllegalStateException.class, () -> categoriaService.eliminar(5)).getMessage().contains("inactiva"));

        CategoriaNivelEscrituraDTO d = dto("Open Small");
        d.setActiva(false);
        assertEquals("Inactiva", categoriaService.actualizar(5, d).getEstadoCategoriaNivel().getNombre());
    }
}
