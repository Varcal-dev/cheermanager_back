package com.varcal.cheermanager.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.varcal.cheermanager.Models.Clubes.Club;
import com.varcal.cheermanager.repository.Clubes.ClubRepository;

/**
 * Unete: con la API real, un visitante SIN sesion ve el directorio, pero solo de los clubes que aprobaron aparecer;
 * el resto de /api/public sigue cerrado.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ClubPublicoRutasPublicasTest {

    @Autowired MockMvc mvc;
    @Autowired ClubRepository clubes;

    private Club crear(String slug, boolean visible) {
        Club c = new Club();
        c.setNombre("Club " + slug);
        c.setSlug(slug);
        c.setVisibleEnUnete(visible);
        return clubes.save(c);
    }

    @Test
    void sinSesionElDirectorioSoloListaLosClubesQueAprobaron() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        crear("abierto-" + sfx, true);
        crear("cerrado-" + sfx, false);

        mvc.perform(get("/api/public/clubes")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.slug=='abierto-" + sfx + "')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.slug=='cerrado-" + sfx + "')]").isEmpty());
    }

    @Test
    void laFichaSoloSeVeSiElClubAprobo_YNoExponeDatosInternos() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        crear("abierto-" + sfx, true);
        crear("cerrado-" + sfx, false);

        mvc.perform(get("/api/public/clubes/abierto-" + sfx)).andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("abierto-" + sfx))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.planId").doesNotExist())
                .andExpect(jsonPath("$.estadoSuscripcion").doesNotExist())
                .andExpect(jsonPath("$.limiteDeportistas").doesNotExist());
        mvc.perform(get("/api/public/clubes/cerrado-" + sfx)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/clubes/no-existe-" + sfx)).andExpect(status().isNotFound());
    }

    @Test
    void loDemasDeApiPublicSigueCerrado() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        crear("abierto-" + sfx, true);

        // Solo se abrio la LECTURA del directorio y de cada ficha (un segmento).
        mvc.perform(post("/api/public/clubes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/public/clubes/abierto-" + sfx + "/interesados")).andExpect(status().isUnauthorized());
        // El interruptor del club exige sesion.
        mvc.perform(get("/api/interesados/visibilidad")).andExpect(status().isUnauthorized());
    }
}
