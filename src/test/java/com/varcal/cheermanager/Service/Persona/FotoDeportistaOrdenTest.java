package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.mock.web.MockMultipartFile;

import com.varcal.cheermanager.DTO.Persona.UploadFotoDTO;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.File.FileStorageService;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** S-3: al cambiar la foto, la anterior solo se borra cuando la nueva ya quedo guardada y registrada. */
class FotoDeportistaOrdenTest {

    static final String VIEJA = "deportistas/vieja.jpg";
    static final String NUEVA = "deportistas/nueva.jpg";

    DeportistaRepository deportistas;
    FileStorageService archivos;
    FotoDeportistaService servicio;
    Deportista deportista;
    final MockMultipartFile subida = new MockMultipartFile("archivo", "f.jpg", "image/jpeg", new byte[] {1});

    @BeforeEach
    void setUp() {
        deportistas = mock(DeportistaRepository.class);
        archivos = mock(FileStorageService.class);
        deportista = new Deportista();
        deportista.setId(7);
        deportista.setFotoPerfil(VIEJA);
        when(deportistas.findById(7)).thenReturn(Optional.of(deportista));
        servicio = new FotoDeportistaService();
        Fakes.inyectar(servicio, "deportistaRepository", deportistas);
        Fakes.inyectar(servicio, "fileStorageService", archivos);
    }

    @Test
    void siElGuardadoFallaLaFotoAnteriorQuedaIntacta() throws Exception {
        when(archivos.guardarFoto(any(), eq("deportistas"))).thenThrow(new RuntimeException("no es una imagen"));

        UploadFotoDTO r = servicio.guardarFotoDeportista(7, subida);

        assertFalse(r.isExitoso());
        verify(archivos, never()).eliminarFoto(any());
        verify(deportistas, never()).save(any());
        assertEquals(VIEJA, deportista.getFotoPerfil());
    }

    @Test
    void enElCaminoFelizSeGuardaSeRegistraYRecienEntoncesSeBorraLaAnterior() throws Exception {
        when(archivos.guardarFoto(any(), eq("deportistas"))).thenReturn(NUEVA);
        when(deportistas.save(any(Deportista.class))).thenAnswer(i -> i.getArgument(0));

        UploadFotoDTO r = servicio.guardarFotoDeportista(7, subida);

        assertTrue(r.isExitoso());
        assertEquals(NUEVA, deportista.getFotoPerfil());
        InOrder orden = inOrder(archivos, deportistas);
        orden.verify(archivos).guardarFoto(any(), eq("deportistas"));
        orden.verify(deportistas).save(deportista);
        orden.verify(archivos).eliminarFoto(VIEJA);
    }

    @Test
    void siNoSePuedeRegistrarSeDescartaLaNuevaYSeConservaLaAnterior() throws Exception {
        when(archivos.guardarFoto(any(), eq("deportistas"))).thenReturn(NUEVA);
        when(deportistas.save(any(Deportista.class))).thenThrow(new RuntimeException("bd caida"));

        UploadFotoDTO r = servicio.guardarFotoDeportista(7, subida);

        assertFalse(r.isExitoso());
        verify(archivos).eliminarFoto(NUEVA);
        verify(archivos, never()).eliminarFoto(VIEJA);
    }

    @Test
    void siFallaElBorradoDeLaAnteriorLaSubidaIgualEsExitosa() throws Exception {
        when(archivos.guardarFoto(any(), eq("deportistas"))).thenReturn(NUEVA);
        when(deportistas.save(any(Deportista.class))).thenAnswer(i -> i.getArgument(0));
        doThrow(new IOException("disco")).when(archivos).eliminarFoto(VIEJA);

        assertTrue(servicio.guardarFotoDeportista(7, subida).isExitoso());
    }

    @Test
    void sinFotoPreviaNoSeIntentaBorrarNada() throws Exception {
        deportista.setFotoPerfil(null);
        when(archivos.guardarFoto(any(), eq("deportistas"))).thenReturn(NUEVA);
        when(deportistas.save(any(Deportista.class))).thenAnswer(i -> i.getArgument(0));

        assertTrue(servicio.guardarFotoDeportista(7, subida).isExitoso());
        verify(archivos, never()).eliminarFoto(any());
    }
}
