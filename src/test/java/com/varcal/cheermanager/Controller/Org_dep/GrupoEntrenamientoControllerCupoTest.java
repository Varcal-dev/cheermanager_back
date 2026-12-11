package com.varcal.cheermanager.Controller.Org_dep;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import com.varcal.cheermanager.DTO.Org_dep.GrupoEntrenamientoDTO;
import com.varcal.cheermanager.Models.Org_dep.CategoriaNivel;
import com.varcal.cheermanager.Models.Org_dep.GrupoEntrenamiento;
import com.varcal.cheermanager.Models.Org_dep.TipoGrupo;
import com.varcal.cheermanager.repository.Org_dep.CategoriaNivelRepository;
import com.varcal.cheermanager.repository.Org_dep.GrupoEntrenamientoRepository;
import com.varcal.cheermanager.repository.Org_dep.TipoGrupoRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Cupo maximo del grupo: se pide al crearlo y, al editar, se conserva si no llega. */
class GrupoEntrenamientoControllerCupoTest {

    GrupoEntrenamientoRepository grupos;
    GrupoEntrenamientoController controlador;

    @BeforeEach
    void setUp() {
        grupos = mock(GrupoEntrenamientoRepository.class);
        TipoGrupoRepository tipos = mock(TipoGrupoRepository.class);
        CategoriaNivelRepository categorias = mock(CategoriaNivelRepository.class);
        when(tipos.findById(1)).thenReturn(Optional.of(new TipoGrupo()));
        when(categorias.findById(2)).thenReturn(Optional.of(new CategoriaNivel()));
        when(grupos.save(any(GrupoEntrenamiento.class))).thenAnswer(i -> i.getArgument(0));
        controlador = new GrupoEntrenamientoController();
        Fakes.inyectar(controlador, "grupoRepo", grupos);
        Fakes.inyectar(controlador, "tipoGrupoRepo", tipos);
        Fakes.inyectar(controlador, "categoriaNivelRepo", categorias);
    }

    @Test
    void crearUnGrupoSinCupoMaximoSeRechaza() {
        ResponseEntity<?> r = controlador.crear(new GrupoEntrenamientoDTO("Peewee", 1, 2, null));

        assertEquals(400, r.getStatusCode().value());
        assertTrue(String.valueOf(r.getBody()).contains("cantidad máxima"), String.valueOf(r.getBody()));
        verify(grupos, never()).save(any());
    }

    @Test
    void crearUnGrupoGuardaSuCupoMaximo() {
        ResponseEntity<?> r = controlador.crear(new GrupoEntrenamientoDTO("Peewee", 1, 2, 18));

        assertEquals(200, r.getStatusCode().value());
        assertEquals(18, ((GrupoEntrenamiento) r.getBody()).getCupoMaximo());
    }

    @Test
    void editarSinCupoConservaElActualYConCupoLoCambia() {
        GrupoEntrenamiento existente = new GrupoEntrenamiento();
        existente.setId(5);
        existente.setCupoMaximo(15);
        when(grupos.findById(5)).thenReturn(Optional.of(existente));

        controlador.actualizar(5, new GrupoEntrenamientoDTO("Peewee B", 1, 2, null));
        assertEquals(15, existente.getCupoMaximo());
        assertEquals("Peewee B", existente.getNombre());

        controlador.actualizar(5, new GrupoEntrenamientoDTO("Peewee B", 1, 2, 12));
        assertEquals(12, existente.getCupoMaximo());
    }

    @Test
    void unGrupoAntiguoSinCupoPropioSePuedeEditarSinPedirleUno() {
        GrupoEntrenamiento antiguo = new GrupoEntrenamiento();
        antiguo.setId(6);
        when(grupos.findById(6)).thenReturn(Optional.of(antiguo));

        ResponseEntity<?> r = controlador.actualizar(6, new GrupoEntrenamientoDTO("Junior", 1, 2, null));

        assertEquals(200, r.getStatusCode().value());
        assertNull(antiguo.getCupoMaximo());
    }
}
