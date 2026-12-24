package com.varcal.cheermanager.Service.Persona;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Date;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.varcal.cheermanager.DTO.Persona.DeportistaVistaDTO;
import com.varcal.cheermanager.repository.Org_dep.DeportistaPerteneceGrupoRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaAcudienteRepository;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

/** 2.6 (P1, P2): el documento se guarda normalizado y el listado entrega documento y tipo a la ficha de edicion. */
class DocumentoNormalizadoTest {

    @Test
    void puntosComasYEspaciosNoCambianElDocumento() {
        assertEquals("1117500", VinculosPersonaService.normalizarDocumento("1.117.500"));
        assertEquals("1117500", VinculosPersonaService.normalizarDocumento(" 1 117 500 "));
        assertEquals("1117500", VinculosPersonaService.normalizarDocumento("1,117,500"));
        assertEquals("AB123", VinculosPersonaService.normalizarDocumento("AB123"));
        assertNull(VinculosPersonaService.normalizarDocumento("  "));
        assertNull(VinculosPersonaService.normalizarDocumento(null));
    }

    @Test
    void elListadoTraeDocumentoYTipoParaLaFichaDeEdicion() {
        DeportistaRepository deportistas = mock(DeportistaRepository.class);
        Object[] fila = new Object[23];
        fila[0] = 1;
        fila[1] = 10;
        fila[2] = "Ana";
        fila[3] = "Perez";
        fila[6] = Date.valueOf("2012-03-04");
        fila[21] = "1117500";
        fila[22] = "TI";
        when(deportistas.obtenerDeportistasConDetalles()).thenReturn(java.util.Collections.singletonList(fila));
        DeportistaConsultaService service = new DeportistaConsultaService();
        ReflectionTestUtils.setField(service, "deportistaRepository", deportistas);
        ReflectionTestUtils.setField(service, "deportistaPerteneceGrupoRepository",
                mock(DeportistaPerteneceGrupoRepository.class));
        ReflectionTestUtils.setField(service, "deportistaAcudienteRepository",
                mock(DeportistaAcudienteRepository.class));

        List<DeportistaVistaDTO> lista = service.listarDeportistasConDetalles();

        assertEquals("1117500", lista.get(0).getNumeroDocumento());
        assertEquals("TI", lista.get(0).getTipoDocumento());
    }
}
