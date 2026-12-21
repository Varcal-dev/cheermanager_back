package com.varcal.cheermanager.Tenant;

import com.varcal.cheermanager.Service.Legal.LegalService;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.varcal.cheermanager.Models.Auth.Permiso;
import com.varcal.cheermanager.repository.Auth.PermisoRepository;

/**
 * PRUEBA CLAVE DE LA FASE 1: un club jamas ve ni toca datos de otro.
 * Recorre la API real (login -> token con clubId -> endpoints) con dos clubes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.bootstrap.admin-username=superadmin",
        "app.bootstrap.admin-email=root@plataforma.test",
        "app.bootstrap.admin-password=ClaveSuperSegura1",
        // Esta prueba lee el token del JSON del login; por defecto ya solo viaja en la cookie.
        "app.seguridad.token-en-cuerpo=true" })
class AislamientoEntreClubesTest {

    private static final String PASS = "ClaveClub12345";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PermisoRepository permisoRepository;
    @Autowired com.varcal.cheermanager.repository.Personas.EstadoPersonaRepository estadoPersonaRepository;
    @Autowired com.varcal.cheermanager.repository.Personas.DeportistaRepository deportistaRepository;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired com.varcal.cheermanager.repository.Personas.GeneroRepository generoRepository;

    /** Genero es un catalogo global: el alta de un deportista exige uno que exista. */
    private int generoParaPruebas() {
        return generoRepository.findAll().stream().findFirst().orElseGet(() -> {
            com.varcal.cheermanager.Models.Personas.Genero g = new com.varcal.cheermanager.Models.Personas.Genero();
            g.setGenero("Femenino");
            return generoRepository.save(g);
        }).getId();
    }

    @BeforeEach
    void permisosBase() {
        darClaveComoPropia("root@plataforma.test");
        for (String n : List.of("ver_nivel", "crear_nivel", "modificar_nivel", "eliminar_nivel", "asignar_permiso",
                "ver_roles", "gestionar_roles", "crear_deportista", "ver_deportista",
                "ver_acudientes", "gestionar_acudientes", "ver_temporadas", "gestionar_temporadas",
                "ver_consentimientos", "gestionar_consentimientos", "ver_onboarding", "restablecer_clave_usuario",
                "ver_descuento", "gestionar_descuento", "ver_convenio", "gestionar_convenio")) {
            boolean existe = permisoRepository.findAll().stream().anyMatch(p -> n.equals(p.getNombre()));
            if (!existe) {
                Permiso p = new Permiso();
                p.setNombre(n);
                permisoRepository.save(p);
            }
        }
    }

    /**
     * El superadmin del arranque y el administrador de un club nuevo nacen con la clave pendiente de cambio y la API
     * no les deja hacer nada mas. Estas pruebas tratan de otra cosa: se les da la clave por cambiada.
     */
    private void darClaveComoPropia(String email) {
        assertEquals(1, jdbc.update("UPDATE usuarios SET requiere_cambio_password = FALSE WHERE email = ?", email));
    }

    private String login(String email, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)))).andReturn();
        if (r.getResponse().getStatus() != 200) {
            return null;
        }
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private int crearClub(String superToken, String nombre, String adminEmail) throws Exception {
        return crearClub(superToken, nombre, adminEmail, false); // sin plantilla: los tests parten de un club vacio
    }

    private int crearClub(String superToken, String nombre, String adminEmail, boolean plantilla) throws Exception {
        int id = registrarClub(superToken, nombre, adminEmail, plantilla);
        darClaveComoPropia(adminEmail);
        aceptarDocumentosLegales(id, adminEmail);
        return id;
    }

    /**
     * Mientras el club no acepte la version vigente de Terminos y Politica, la API rechaza sus escrituras con 428
     * (JwtTokenFilter). Estas pruebas tratan del aislamiento, no del flujo legal: se da por aceptado.
     */
    private void aceptarDocumentosLegales(int clubId, String adminEmail) {
        LegalService.VERSIONES_VIGENTES.forEach((tipo, version) -> assertEquals(1, jdbc.update(
                "INSERT INTO aceptaciones_legales (club_id, usuario_id, tipo, version, fecha) "
                        + "VALUES (?, (SELECT id FROM usuarios WHERE email = ?), ?, ?, CURRENT_TIMESTAMP)",
                clubId, adminEmail, tipo, version)));
    }

    /** Crea el club por la API y deja a su administrador tal como queda: obligado a cambiar la clave. */
    private int registrarClub(String superToken, String nombre, String adminEmail, boolean plantilla) throws Exception {
        MvcResult r = mvc.perform(post("/api/clubes").header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("nombre", nombre, "adminUsername", "admin_" + UUID.randomUUID().toString().substring(0, 8),
                        "adminEmail", adminEmail, "adminPassword", PASS, "cargarPlantilla", plantilla))))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("id").asInt();
    }

    @Test
    void unClubNoVeNiTocaLosDatosDeOtro() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        assertNotNull(superToken, "el superadmin debe poder entrar");

        int clubA = crearClub(superToken, "Club Alfa " + sfx, "a-" + sfx + "@alfa.test");
        int clubB = crearClub(superToken, "Club Beta " + sfx, "b-" + sfx + "@beta.test");
        assertNotEquals(clubA, clubB);

        String tokenA = login("a-" + sfx + "@alfa.test", PASS);
        String tokenB = login("b-" + sfx + "@beta.test", PASS);
        assertNotNull(tokenA);
        assertNotNull(tokenB);

        // A crea un nivel
        MvcResult creado = mvc.perform(post("/api/niveles").header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Infantil\"}"))
                .andExpect(status().is2xxSuccessful()).andReturn();
        int idA = json.readTree(creado.getResponse().getContentAsString()).get("id").asInt();

        // A lo ve; B NO lo ve en la lista ni por id
        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/niveles/" + idA).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().is4xxClientError());

        // B no puede modificar ni borrar el nivel de A (IDOR)
        mvc.perform(put("/api/niveles/" + idA).header("Authorization", "Bearer " + tokenB)
                .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Hackeado\"}"))
                .andExpect(status().is4xxClientError());
        mvc.perform(delete("/api/niveles/" + idA).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/niveles/" + idA).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Infantil"));

        // La unicidad es POR CLUB: B puede tener un nivel con el mismo nombre
        mvc.perform(post("/api/niveles").header("Authorization", "Bearer " + tokenB)
                .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Infantil\"}"))
                .andExpect(status().is2xxSuccessful());

        // Roles: cada club solo ve los suyos (JPQL del conteo filtrado)
        // Un club nuevo recibe los roles de plantilla: ADMIN, Entrenador, Deportista, Acudiente y los adicionales.
        // Si el filtro por club fallara, A veria tambien los de B: el conteo se duplicaria y los ids se mezclarian.
        int rolesDePlantilla = 4 + com.varcal.cheermanager.Service.Clubes.RolesPlantilla.ROLES_ADICIONALES.size();
        java.util.Set<Integer> rolesA = idsDeRoles(tokenA);
        java.util.Set<Integer> rolesB = idsDeRoles(tokenB);
        assertEquals(rolesDePlantilla, rolesA.size(), "A solo debe ver sus propios roles");
        assertEquals(rolesDePlantilla, rolesB.size(), "B solo debe ver sus propios roles");
        assertTrue(java.util.Collections.disjoint(rolesA, rolesB), "ningun rol puede ser visible para los dos clubes");

        // Un admin de club NO es superadmin
        mvc.perform(get("/api/clubes").header("Authorization", "Bearer " + tokenA)).andExpect(status().isForbidden());
    }

    private java.util.Set<Integer> idsDeRoles(String token) throws Exception {
        String cuerpo = mvc.perform(get("/api/usuario/rol/listar-con-usuarios").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        json.readTree(cuerpo).forEach(r -> ids.add(r.get("id").asInt()));
        return ids;
    }

    /** Una clave puesta por otra persona obliga a cambiarla: hasta entonces la API solo deja hacer eso. */
    @Test
    void conLaClavePendienteLaApiSoloDejaCambiarla() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        String email = "k-" + sfx + "@kappa.test";
        registrarClub(superToken, "Club Kappa " + sfx, email, false);
        String token = login(email, PASS);
        assertNotNull(token);

        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CAMBIO_PASSWORD_REQUERIDO"));
        mvc.perform(get("/api/usuario/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        String cambio = mvc.perform(post("/api/change-password").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("currentPassword", PASS, "newPassword", "ClavePropia12345"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String tokenNuevo = json.readTree(cambio).get("token").asText();

        // Cambiar la clave cierra la sesion anterior (S1); la respuesta trae una sesion nueva.
        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + tokenNuevo)).andExpect(status().isOk());
    }

    @Test
    void unAdminDeClubNoPuedeDarseUnPermisoDePlataforma() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        crearClub(superToken, "Club Gamma " + sfx, "g-" + sfx + "@gamma.test");
        String tokenG = login("g-" + sfx + "@gamma.test", PASS);

        Integer idClubes = permisoRepository.findAll().stream()
                .filter(p -> "gestionar_clubes".equals(p.getNombre())).findFirst().orElseThrow().getId();
        // roles del club G
        JsonNode roles = json.readTree(mvc.perform(get("/api/roles").header("Authorization", "Bearer " + tokenG))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        int rolId = roles.get(0).get("id").asInt();

        mvc.perform(post("/api/roles/asignar-permisos").header("Authorization", "Bearer " + tokenG)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("rolId", rolId, "permisoIds", List.of(idClubes)))))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void clubSuspendidoPierdeElAccesoYLoginNoRevelaSiElCorreoExiste() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        int club = crearClub(superToken, "Club Delta " + sfx, "d-" + sfx + "@delta.test");
        String token = login("d-" + sfx + "@delta.test", PASS);
        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        mvc.perform(patch("/api/clubes/" + club + "/activo").header("Authorization", "Bearer " + superToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}")).andExpect(status().isOk());

        // el token existente deja de servir y no se puede volver a entrar
        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        assertNull(login("d-" + sfx + "@delta.test", PASS));

        // mismo mensaje para correo inexistente y clave mala
        String m1 = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nadie@nada.test\",\"password\":\"x\"}")).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String m2 = mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"root@plataforma.test\",\"password\":\"mala\"}")).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertEquals(m1, m2);
    }

    /** FASE 2: un club no puede apuntar a un nivel de otro club con un id suelto (Integer sin relacion JPA). */
    @Test
    void deportistaNoPuedeUsarUnNivelDeOtroClub() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        com.varcal.cheermanager.Models.Personas.EstadoPersona estado = estadoPersonaRepository.findAll().stream().findFirst()
                .orElseGet(() -> {
                    com.varcal.cheermanager.Models.Personas.EstadoPersona e = new com.varcal.cheermanager.Models.Personas.EstadoPersona();
                    e.setEstado("Activo");
                    return estadoPersonaRepository.save(e);
                });
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        crearClub(superToken, "Club Delta " + sfx, "d-" + sfx + "@delta.test");
        crearClub(superToken, "Club Epsilon " + sfx, "e-" + sfx + "@epsilon.test");
        String tokenD = login("d-" + sfx + "@delta.test", PASS);
        String tokenE = login("e-" + sfx + "@epsilon.test", PASS);

        int nivelD = json.readTree(mvc.perform(post("/api/niveles").header("Authorization", "Bearer " + tokenD)
                .contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Elite\"}"))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString()).get("id").asInt();

        String cuerpo = "{\"nombre\":\"Ana\",\"apellidos\":\"Prueba\",\"numeroDocumento\":\"DOC" + sfx
                + "\",\"tipoDocumento\":\"CC\",\"generoId\":" + generoParaPruebas()
                + ",\"estadoId\":" + estado.getId() + ",\"nivelActualId\":" + nivelD + "}";

        // E intenta usar el nivel de D: rechazado y NO se guarda nada
        MvcResult rechazado = mvc.perform(post("/api/deportistas").header("Authorization", "Bearer " + tokenE)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andReturn();
        assertEquals(400, rechazado.getResponse().getStatus(), "debe rechazar un nivel de otro club");
        // el motivo debe ser el nivel ajeno (no un cuerpo invalido ni un error interno)
        assertTrue(rechazado.getResponse().getContentAsString().contains("Nivel no encontrado"),
                "el rechazo debe ser por el nivel de otro club: " + rechazado.getResponse().getContentAsString());
        // y no quedo nada a medias: el listado del club E no contiene a esa persona
        // (si el endpoint de listado exigiera otro permiso, el test lo mostraria como 403)
        MvcResult listado = mvc.perform(get("/api/deportistas").header("Authorization", "Bearer " + tokenE)).andReturn();
        assertFalse(listado.getResponse().getContentAsString().contains("DOC" + sfx),
                "no debe haber quedado ningun deportista a medias");

        // D si puede usar su propio nivel
        mvc.perform(post("/api/deportistas").header("Authorization", "Bearer " + tokenD)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk());
    }

    /** TEN-02: lo mismo con el convenio (otro Integer suelto en Deportista): un club no puede usar el de otro. */
    @Test
    void deportistaNoPuedeUsarUnConvenioDeOtroClub() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        com.varcal.cheermanager.Models.Personas.EstadoPersona estado = estadoPersonaRepository.findAll().stream().findFirst()
                .orElseGet(() -> {
                    com.varcal.cheermanager.Models.Personas.EstadoPersona e = new com.varcal.cheermanager.Models.Personas.EstadoPersona();
                    e.setEstado("Activo");
                    return estadoPersonaRepository.save(e);
                });
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        crearClub(superToken, "Club Zeta " + sfx, "z-" + sfx + "@zeta.test");
        crearClub(superToken, "Club Eta " + sfx, "h-" + sfx + "@eta.test");
        String tokenZ = login("z-" + sfx + "@zeta.test", PASS);
        String tokenH = login("h-" + sfx + "@eta.test", PASS);

        int descuentoZ = json.readTree(mvc.perform(post("/api/descuentos").header("Authorization", "Bearer " + tokenZ)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Empresa\",\"porcentaje\":10,\"fechaInicio\":\"2026-01-01\",\"activo\":true}"))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString()).get("id").asInt();
        int convenioZ = json.readTree(mvc.perform(post("/api/convenios").header("Authorization", "Bearer " + tokenZ)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombreEmpresa\":\"Acme " + sfx + "\",\"descuentoId\":" + descuentoZ + "}"))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString()).get("id").asInt();

        String cuerpo = "{\"nombre\":\"Luis\",\"apellidos\":\"Prueba\",\"numeroDocumento\":\"CNV" + sfx
                + "\",\"tipoDocumento\":\"CC\",\"generoId\":" + generoParaPruebas()
                + ",\"estadoId\":" + estado.getId() + ",\"convenioId\":" + convenioZ + "}";

        // H intenta usar el convenio de Z: rechazado y NO se guarda nada
        MvcResult rechazado = mvc.perform(post("/api/deportistas").header("Authorization", "Bearer " + tokenH)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andReturn();
        assertEquals(400, rechazado.getResponse().getStatus(), "debe rechazar un convenio de otro club");
        assertTrue(rechazado.getResponse().getContentAsString().contains("Convenio no encontrado"),
                "el rechazo debe ser por el convenio de otro club: " + rechazado.getResponse().getContentAsString());
        MvcResult listado = mvc.perform(get("/api/deportistas").header("Authorization", "Bearer " + tokenH)).andReturn();
        assertFalse(listado.getResponse().getContentAsString().contains("CNV" + sfx),
                "no debe haber quedado ningun deportista a medias");

        // Z si puede usar su propio convenio
        mvc.perform(post("/api/deportistas").header("Authorization", "Bearer " + tokenZ)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk());
    }

    /** FASE 3: acudientes y temporadas son por club; solo una temporada activa; la inscripcion no cruza clubes. */
    @Test
    void acudientesYTemporadasSonPorClub() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        crearClub(superToken, "Club Zeta " + sfx, "z-" + sfx + "@zeta.test");
        crearClub(superToken, "Club Eta " + sfx, "h-" + sfx + "@eta.test");
        String tokenZ = login("z-" + sfx + "@zeta.test", PASS);
        String tokenH = login("h-" + sfx + "@eta.test", PASS);

        int acudiente = json.readTree(mvc.perform(post("/api/acudientes").header("Authorization", "Bearer " + tokenZ)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Marta\",\"apellidos\":\"Lopez\",\"numeroDocumento\":\"D" + sfx + "\",\"telefono\":\"3000000000\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asInt();

        // el otro club no lo ve ni por id ni en la lista
        mvc.perform(get("/api/acudientes/" + acudiente).header("Authorization", "Bearer " + tokenH))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/acudientes").header("Authorization", "Bearer " + tokenH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        // y no puede borrarlo
        mvc.perform(delete("/api/acudientes/" + acudiente).header("Authorization", "Bearer " + tokenH))
                .andExpect(status().is4xxClientError());

        // solo una temporada activa por club
        String cuerpo1 = "{\"nombre\":\"2026\",\"fechaInicio\":\"2026-01-01\",\"fechaFin\":\"2026-12-31\"}";
        String cuerpo2 = "{\"nombre\":\"2027\",\"fechaInicio\":\"2027-01-01\",\"fechaFin\":\"2027-12-31\"}";
        int t1 = json.readTree(mvc.perform(post("/api/temporadas").header("Authorization", "Bearer " + tokenZ)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo1))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asInt();
        int t2 = json.readTree(mvc.perform(post("/api/temporadas").header("Authorization", "Bearer " + tokenZ)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo2))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asInt();
        mvc.perform(patch("/api/temporadas/" + t1 + "/activar").header("Authorization", "Bearer " + tokenZ))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/temporadas/" + t2 + "/activar").header("Authorization", "Bearer " + tokenZ))
                .andExpect(status().isOk());
        mvc.perform(get("/api/temporadas/activa").header("Authorization", "Bearer " + tokenZ))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("2027"));
        // el otro club no puede activar la temporada ajena y no tiene ninguna activa
        mvc.perform(patch("/api/temporadas/" + t1 + "/activar").header("Authorization", "Bearer " + tokenH))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/temporadas/activa").header("Authorization", "Bearer " + tokenH))
                .andExpect(status().isNoContent());
    }

    /** FASE 3: un club nuevo con plantilla arranca con niveles/divisiones y el onboarding lo refleja. */
    @Test
    void plantillaInicialYOnboarding() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        String superToken = login("root@plataforma.test", "ClaveSuperSegura1");
        crearClub(superToken, "Club Theta " + sfx, "t-" + sfx + "@theta.test", true);
        String token = login("t-" + sfx + "@theta.test", PASS);

        mvc.perform(get("/api/niveles").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6));
        mvc.perform(get("/api/onboarding").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pasos[?(@.clave=='niveles')].completo").value(true))
                .andExpect(jsonPath("$.pasos[?(@.clave=='temporada')].completo").value(false));
    }
}