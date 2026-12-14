package com.varcal.cheermanager.Controller.Clubes;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;

import com.varcal.cheermanager.Service.Clubes.AdminPlanesService;
import com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PaqueteRequest;
import com.varcal.cheermanager.Service.Clubes.AdminPlanesService.PlanRequest;
import com.varcal.cheermanager.Service.Clubes.HistorialTarifasService;
import com.varcal.cheermanager.Utils.RequiresPermission;
import com.varcal.cheermanager.config.GlobalExceptionHandler;

/** Administracion de planes (V71): permiso de plataforma, rutas y cuerpos de cada endpoint. */
class AdminPlanesControllerTest {

    AdminPlanesService servicio;
    HistorialTarifasService historial;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        servicio = mock(AdminPlanesService.class);
        historial = mock(HistorialTarifasService.class);
        mvc = MockMvcBuilders.standaloneSetup(new AdminPlanesController(servicio, historial))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void todoEndpointExigeElPermisoDeLaPlataforma() {
        int endpoints = 0;
        for (Method m : AdminPlanesController.class.getDeclaredMethods()) {
            if (!AnnotatedElementUtils.hasAnnotation(m, RequestMapping.class)) {
                continue;
            }
            endpoints++;
            RequiresPermission p = m.getAnnotation(RequiresPermission.class);
            assertNotNull(p, m.getName() + " no declara permiso");
            assertEquals("gestionar_clubes", p.value(), m.getName());
        }
        assertEquals(10, endpoints, "cambio la cantidad de endpoints: revisa que cada uno siga protegido");
    }

    @Test
    void elCambioDePrecioLlegaAlServicioConSuAlcance() throws Exception {
        when(servicio.actualizar(anyInt(), any())).thenReturn(List.of());
        mvc.perform(put("/api/planes-saas/5").contentType(MediaType.APPLICATION_JSON)
                .content("{\"precioMensual\":150000,\"alcance\":{\"tipo\":\"PERSONALIZADO\",\"clubIds\":[2,7]}}"))
                .andExpect(status().isOk());

        ArgumentCaptor<PlanRequest> req = ArgumentCaptor.forClass(PlanRequest.class);
        verify(servicio).actualizar(eq(5), req.capture());
        assertEquals(0, new BigDecimal("150000").compareTo(req.getValue().precioMensual()));
        assertEquals("PERSONALIZADO", req.getValue().alcance().tipo());
        assertEquals(List.of(2, 7), req.getValue().alcance().clubIds());
        assertNull(req.getValue().nombre(), "lo que no se envia no cambia");
    }

    @Test
    void crearUnPlanDevuelve201() throws Exception {
        when(servicio.crear(any())).thenReturn(List.of());
        mvc.perform(post("/api/planes-saas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"pro_anual\",\"nombre\":\"Pro anual\",\"maxDeportistas\":80,\"precioMensual\":199000}"))
                .andExpect(status().isCreated());
        verify(servicio).crear(any());
    }

    @Test
    void laRutaDelPaqueteNoSeConfundeConLaDelPlan() throws Exception {
        when(servicio.actualizarPaquete(anyInt(), any())).thenReturn(List.of());
        mvc.perform(put("/api/planes-saas/paquetes/9").contentType(MediaType.APPLICATION_JSON)
                .content("{\"activo\":false}")).andExpect(status().isOk());

        ArgumentCaptor<PaqueteRequest> req = ArgumentCaptor.forClass(PaqueteRequest.class);
        verify(servicio).actualizarPaquete(eq(9), req.capture());
        assertEquals(Boolean.FALSE, req.getValue().activo());
        verify(servicio, never()).actualizar(anyInt(), any());
    }

    @Test
    void crearUnPaqueteSeAsociaAlPlanDeLaRuta() throws Exception {
        when(servicio.crearPaquete(anyInt(), any())).thenReturn(List.of());
        mvc.perform(post("/api/planes-saas/3/paquetes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"+25\",\"deportistasExtra\":25,\"precioMensual\":40000}"))
                .andExpect(status().isCreated());
        verify(servicio).crearPaquete(eq(3), any());
    }

    @Test
    void laFuncionDeUnPlanSeActivaOSeQuita() throws Exception {
        when(servicio.fijarFuncionDelPlan(anyInt(), any(), eq(false)))
                .thenReturn(new AdminPlanesService.CambioFuncion(4, new AdminPlanesService.Matriz(List.of(), List.of())));
        mvc.perform(put("/api/planes-saas/2/funciones/VIAJES").contentType(MediaType.APPLICATION_JSON)
                .content("{\"habilitada\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.clubesAfectados").value(4));
        verify(servicio).fijarFuncionDelPlan(2, "VIAJES", false);
    }

    @Test
    void laExcepcionSinHabilitadaVuelveAlPlan() throws Exception {
        when(servicio.fijarExcepcion(anyInt(), any(), any(), any())).thenReturn(List.of());
        mvc.perform(put("/api/planes-saas/clubes/6/excepciones/TIENDA").contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"cortesia\"}")).andExpect(status().isOk());
        verify(servicio).fijarExcepcion(6, "TIENDA", null, "cortesia");
    }

    @Test
    void lasExcepcionesDeUnClubSeConsultanPorSuId() throws Exception {
        when(servicio.excepciones(6)).thenReturn(List.of());
        mvc.perform(get("/api/planes-saas/clubes/6/excepciones")).andExpect(status().isOk());
        verify(servicio).excepciones(6);
    }

    @Test
    void unErrorDeNegocioDelServicioEsUn400ConSuMensaje() throws Exception {
        when(servicio.actualizar(anyInt(), any())).thenThrow(new RuntimeException("No se puede bajar el cupo a 10"));
        mvc.perform(put("/api/planes-saas/5").contentType(MediaType.APPLICATION_JSON).content("{\"maxDeportistas\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("No se puede bajar el cupo a 10"));
    }

    @Test
    void elHistorialPideUnLimiteRazonable() throws Exception {
        when(historial.listar(100)).thenReturn(List.of());
        mvc.perform(get("/api/planes-saas/historial")).andExpect(status().isOk());
        verify(historial).listar(100);
        mvc.perform(get("/api/planes-saas/historial?limite=20")).andExpect(status().isOk());
        verify(historial).listar(20);
    }
}
