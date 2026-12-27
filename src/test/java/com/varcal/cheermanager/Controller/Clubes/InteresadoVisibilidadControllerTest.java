package com.varcal.cheermanager.Controller.Clubes;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.varcal.cheermanager.Service.Clubes.ClubPublicoService;
import com.varcal.cheermanager.Service.Clubes.InteresadoService;
import com.varcal.cheermanager.config.GlobalExceptionHandler;

/** El interruptor "Aparecer en Unete" de la pantalla de Pre-inscripciones. */
class InteresadoVisibilidadControllerTest {

    ClubPublicoService publico;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        publico = mock(ClubPublicoService.class);
        mvc = MockMvcBuilders.standaloneSetup(new InteresadoController(mock(InteresadoService.class), publico, mock(com.varcal.cheermanager.Service.Clubes.InteresadoConversionService.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void consultaSiElClubApareceEnUnete() throws Exception {
        when(publico.estaVisible()).thenReturn(true);
        mvc.perform(get("/api/interesados/visibilidad")).andExpect(status().isOk())
                .andExpect(jsonPath("$.visible").value(true));
    }

    @Test
    void elClubLoActivaYLoRetira() throws Exception {
        when(publico.configurarVisibilidad(true)).thenReturn(true);
        when(publico.configurarVisibilidad(false)).thenReturn(false);

        mvc.perform(put("/api/interesados/visibilidad").contentType(MediaType.APPLICATION_JSON).content("{\"visible\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.visible").value(true));
        mvc.perform(put("/api/interesados/visibilidad").contentType(MediaType.APPLICATION_JSON).content("{\"visible\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.visible").value(false));
        verify(publico).configurarVisibilidad(true);
        verify(publico).configurarVisibilidad(false);
    }

    @Test
    void sinElCampoVisibleEsUn400YNoCambiaNada() throws Exception {
        mvc.perform(put("/api/interesados/visibilidad").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", Matchers.containsString("visible: ")));
        verify(publico, never()).configurarVisibilidad(anyBoolean());
    }

    @Test
    void laRutaDeVisibilidadNoSeConfundeConElIdDeUnInteresado() throws Exception {
        // PUT /api/interesados/{id} (Integer) y /api/interesados/visibilidad conviven: gana la ruta literal.
        when(publico.configurarVisibilidad(true)).thenReturn(true);
        mvc.perform(put("/api/interesados/visibilidad").contentType(MediaType.APPLICATION_JSON).content("{\"visible\":true}"))
                .andExpect(status().isOk());
    }
}
