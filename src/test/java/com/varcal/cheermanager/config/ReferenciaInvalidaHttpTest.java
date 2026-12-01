package com.varcal.cheermanager.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.varcal.cheermanager.Tenant.ReferenciaInvalidaException;
import com.varcal.cheermanager.Tenant.TenantContext;

/**
 * Una referencia que no existe (o es de otro club) llega al usuario como 400 con su mensaje; en cambio, la falta de club en
 * el contexto es un error interno y NO debe mostrar su texto.
 */
class ReferenciaInvalidaHttpTest {

    @RestController
    static class ControladorPrueba {
        @GetMapping("/t/referencia")
        public String referencia() {
            throw new ReferenciaInvalidaException("Nivel no encontrado con ID: 7");
        }

        @GetMapping("/t/sin-club")
        public int sinClub() {
            return TenantContext.require();
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        TenantContext.clear();
        mvc = MockMvcBuilders.standaloneSetup(new ControladorPrueba()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void limpiar() {
        TenantContext.clear();
    }

    @Test
    void unaReferenciaInvalidaEsUn400ConSuMensaje() throws Exception {
        mvc.perform(get("/t/referencia")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Nivel no encontrado con ID: 7"));
    }

    @Test
    void laFaltaDeClubEnElContextoSigueSiendoUnErrorInternoSinDetalle() throws Exception {
        mvc.perform(get("/t/sin-club")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message", Matchers.not(Matchers.containsString("tenant"))))
                .andExpect(jsonPath("$.message", Matchers.not(Matchers.containsString("club"))));
    }
}
