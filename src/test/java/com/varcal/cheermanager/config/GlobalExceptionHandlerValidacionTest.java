package com.varcal.cheermanager.config;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Un cuerpo invalido devuelve en el mensaje TODOS los campos con error, ordenados por nombre: la validacion no
 * garantiza ningun orden, y asi el usuario ve de una vez lo que debe corregir. Con un solo error sigue siendo
 * "campo: mensaje".
 */
class GlobalExceptionHandlerValidacionTest {

    public static class Cuerpo {
        @NotBlank(message = "El nombre es obligatorio")
        public String nombre;
        @NotNull(message = "La edad es obligatoria")
        @Min(value = 1, message = "La edad debe ser positiva")
        public Integer edad;
        @NotBlank(message = "El correo es obligatorio")
        public String correo;
    }

    @RestController
    static class ControladorPrueba {
        @PostMapping("/t/cuerpo")
        public Cuerpo crear(@Valid @RequestBody Cuerpo c) {
            return c;
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.standaloneSetup(new ControladorPrueba()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void conVariosErroresElMensajeTraeTodosOrdenadosPorCampo() throws Exception {
        // Se repite: antes el campo mostrado dependia del orden interno de la validacion y cambiaba entre corridas.
        for (int i = 0; i < 20; i++) {
            mvc.perform(post("/t/cuerpo").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(
                            "correo: El correo es obligatorio; edad: La edad es obligatoria; nombre: El nombre es obligatorio"));
        }
    }

    @Test
    void conUnSoloErrorElMensajeEsElDeSiempre() throws Exception {
        mvc.perform(post("/t/cuerpo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Ana\",\"edad\":20,\"correo\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("correo: El correo es obligatorio"));
    }

    @Test
    void unValorFueraDeRangoSeIndicaConSuPropioMensaje() throws Exception {
        mvc.perform(post("/t/cuerpo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Ana\",\"edad\":0,\"correo\":\"a@b.co\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("edad: La edad debe ser positiva")));
    }

    @Test
    void unCuerpoValidoSigueSiendoValido() throws Exception {
        mvc.perform(post("/t/cuerpo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Ana\",\"edad\":20,\"correo\":\"a@b.co\"}"))
                .andExpect(status().isOk());
    }
}
