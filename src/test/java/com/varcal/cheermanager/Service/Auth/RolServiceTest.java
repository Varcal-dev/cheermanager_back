package com.varcal.cheermanager.Service.Auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.varcal.cheermanager.Models.Auth.Permiso;
import com.varcal.cheermanager.Models.Auth.Rol;
import com.varcal.cheermanager.Models.Funcionalidad.Auditoria;
import com.varcal.cheermanager.Service.Funcionalidad.AuditoriaService;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.repository.Auth.PermisoRepository;
import com.varcal.cheermanager.repository.Auth.RolRepository;
import com.varcal.cheermanager.testsupport.Fakes;

/** Reglas de roles: el Administrador es intocable, los permisos de plataforma no llegan a un club y todo cambio se audita. */
class RolServiceTest {

    RolRepository roles = mock(RolRepository.class);
    PermisoRepository permisos = mock(PermisoRepository.class);
    JerarquiaAccesoService jerarquia = mock(JerarquiaAccesoService.class);
    AuditoriaService auditoria = mock(AuditoriaService.class);
    RolService servicio;

    @BeforeEach
    void preparar() {
        TenantContext.set(2);
        servicio = new RolService(roles, permisos);
        Fakes.inyectar(servicio, "auditoriaService", auditoria);
        Fakes.inyectar(servicio, "jerarquia", jerarquia);
        when(roles.save(any(Rol.class))).thenAnswer(a -> a.getArgument(0));
    }

    @AfterEach
    void limpiar() {
        TenantContext.clear();
    }

    private static Rol rol(int id, String nombre, String... permisosActuales) {
        Rol r = new Rol();
        r.setId(id);
        r.setNombre(nombre);
        Set<Permiso> set = new HashSet<>();
        for (String p : permisosActuales) set.add(permiso(p));
        r.setPermisos(set);
        return r;
    }

    private static Permiso permiso(String nombre) {
        Permiso p = new Permiso();
        p.setNombre(nombre);
        return p;
    }

    private static ResponseStatusException conflicto(Runnable accion) {
        return assertThrows(ResponseStatusException.class, accion::run);
    }

    @Test
    void elAdministradorNoSePuedeRenombrar() {
        when(roles.findById(1)).thenReturn(Optional.of(rol(1, JerarquiaAccesoService.ROL_ADMINISTRADOR)));
        Rol nuevo = rol(1, "Jefe");
        ResponseStatusException e = conflicto(() -> servicio.modificarRol(1, nuevo));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(roles, never()).save(any(Rol.class));
    }

    @Test
    void elAdministradorNoSePuedeEliminar() {
        when(roles.findById(1)).thenReturn(Optional.of(rol(1, JerarquiaAccesoService.ROL_ADMINISTRADOR)));
        ResponseStatusException e = conflicto(() -> servicio.deleteRol(1));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(roles, never()).deleteById(any());
    }

    @Test
    void unRolConUsuariosNoSeEliminaYUnoSinUsuariosSi() {
        when(roles.findById(5)).thenReturn(Optional.of(rol(5, "Entrenador auxiliar")));
        when(roles.listarRolesConConteo()).thenReturn(List.<Object[]>of(new Object[] { 5, "Entrenador auxiliar", 3L }));
        ResponseStatusException e = conflicto(() -> servicio.deleteRol(5));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(roles, never()).deleteById(any());

        when(roles.listarRolesConConteo()).thenReturn(List.<Object[]>of(new Object[] { 5, "Entrenador auxiliar", 0L }));
        servicio.deleteRol(5);
        verify(roles).deleteById(5);
    }

    @Test
    void eliminarUnRolInexistenteNoHaceNada() {
        when(roles.findById(99)).thenReturn(Optional.empty());
        servicio.deleteRol(99);
        verify(roles, never()).deleteById(any());
    }

    @Test
    void crearUnRolIgnoraElIdYLosPermisosQueVienenEnElBody() {
        Rol body = rol(77, "Tesorero junior", "gestionar_clubes", "ver_pagos");
        Rol guardado = servicio.createRol(body);
        assertNull(guardado.getId(), "el id lo pone la base, no el body");
        assertTrue(guardado.getPermisos().isEmpty(), "los permisos solo se asignan por assignPermissionsToRol, que valida");
    }

    @Test
    void unClubNoPuedeAsignarPermisosDePlataforma() {
        when(roles.findById(5)).thenReturn(Optional.of(rol(5, "Contador")));
        when(permisos.findAllById(any())).thenReturn(List.of(permiso("ver_pagos"), permiso("gestionar_clubes")));
        RuntimeException e = assertThrows(RuntimeException.class, () -> servicio.assignPermissionsToRol(5, List.of(1, 2)));
        assertTrue(e.getMessage().contains("plataforma"), e.getMessage());
        verify(roles, never()).save(any(Rol.class));
    }

    @Test
    void elAdministradorDebeConservarLosPermisosDeRescate() {
        Rol admin = rol(1, JerarquiaAccesoService.ROL_ADMINISTRADOR, "ver_roles", "gestionar_roles", "asignar_permiso", "ver_pagos");
        when(roles.findById(1)).thenReturn(Optional.of(admin));
        // se intenta dejarlo sin "asignar_permiso"
        when(permisos.findAllById(any())).thenReturn(List.of(permiso("ver_roles"), permiso("gestionar_roles"), permiso("ver_pagos")));
        ResponseStatusException e = conflicto(() -> servicio.assignPermissionsToRol(1, List.of(1, 2, 3)));
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        verify(roles, never()).save(any(Rol.class));
    }

    @Test
    void asignarPermisosPideElTechoSoloParaLosNuevosYAudita() {
        Rol contador = rol(5, "Contador", "ver_pagos");
        when(roles.findById(5)).thenReturn(Optional.of(contador));
        when(permisos.findAllById(any())).thenReturn(List.of(permiso("ver_pagos"), permiso("ver_gastos")));

        Rol guardado = servicio.assignPermissionsToRol(5, List.of(1, 2));

        assertEquals(Set.of("ver_pagos", "ver_gastos"),
                Set.copyOf(guardado.getPermisos().stream().map(Permiso::getNombre).toList()));
        verify(jerarquia).exigirPuedeOtorgarRoles(List.of(contador));
        verify(jerarquia).exigirPuedeOtorgarPermisos(Set.of("ver_gastos"));   // ver_pagos ya lo tenia: no se vuelve a exigir
        verify(auditoria).registrarEvento(eq("roles"), eq(Auditoria.AccionEnum.PERMISOS), eq(5), any(), anyString());
    }

    @Test
    void unaAsignacionSinCambiosNoGeneraAuditoria() {
        Rol contador = rol(5, "Contador", "ver_pagos");
        when(roles.findById(5)).thenReturn(Optional.of(contador));
        when(permisos.findAllById(any())).thenReturn(List.of(permiso("ver_pagos")));
        servicio.assignPermissionsToRol(5, List.of(1));
        verify(auditoria, never()).registrarEvento(anyString(), any(), any(), any(), any());
    }

    @Test
    void asignarPermisosAUnRolInexistenteFalla() {
        when(roles.findById(404)).thenReturn(Optional.empty());
        assertThrows(RuntimeException.class, () -> servicio.assignPermissionsToRol(404, List.of(1)));
    }
}
