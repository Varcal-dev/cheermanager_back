package com.varcal.cheermanager.Service.Gastos;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Service.Gastos.TerceroService.TerceroRequest;

class TerceroServiceTest {
    private final GastosFalsos g = new GastosFalsos();
    private final TerceroService s = new TerceroService(g.terceroRepo, g.personaRepo);

    private static TerceroRequest cc(String num) {
        return new TerceroRequest("PROVEEDOR", "NATURAL", "CC", num, null, "Juan Pérez", false, null, null, null, null, null);
    }

    @Test
    void creaTerceroNaturalConCedula() {
        var t = s.crear(cc("1117500123"));
        assertEquals("PROVEEDOR", t.getClase());
        assertTrue(t.getActivo());
        assertNull(t.getDv());
    }

    @Test
    void nitConDigitoDeVerificacionCorrecto() {
        String dv = String.valueOf(com.varcal.cheermanager.Service.Financiero.FacturacionConfigService.calcularDv("900123456"));
        var t = s.crear(new TerceroRequest("PROVEEDOR", "JURIDICA", "NIT", "900.123.456", dv, "Papelería SAS", true, "a@b.co", "3101234567", null, null, null));
        assertEquals("900123456", t.getNumeroDocumento());
        assertEquals(dv, t.getDv());
    }

    @Test
    void nitConDigitoIncorrectoSeRechaza() {
        String dv = String.valueOf(com.varcal.cheermanager.Service.Financiero.FacturacionConfigService.calcularDv("900123456"));
        String malo = String.valueOf((Integer.parseInt(dv) + 1) % 10);
        var ex = assertThrows(IllegalArgumentException.class, () -> s.crear(
                new TerceroRequest("PROVEEDOR", "JURIDICA", "NIT", "900123456", malo, "Papelería SAS", false, null, null, null, null, null)));
        assertTrue(ex.getMessage().contains("dígito de verificación"));
    }

    @Test
    void personaJuridicaExigeNit() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(
                new TerceroRequest("PROVEEDOR", "JURIDICA", "CC", "1117500123", null, "Empresa", false, null, null, null, null, null)));
    }

    @Test
    void documentoDuplicadoEnElMismoClubSeRechaza() {
        s.crear(cc("1117500123"));
        var ex = assertThrows(IllegalArgumentException.class, () -> s.crear(cc("1117500123")));
        assertTrue(ex.getMessage().contains("Ya existe"));
    }

    @Test
    void mismoDocumentoEnOtroClubEsValido() {
        s.crear(cc("1117500123"));
        g.club = 2;
        assertDoesNotThrow(() -> s.crear(cc("1117500123")));
    }

    @Test
    void editarSinCambiarDocumentoNoChocaConsigoMismo() {
        var t = s.crear(cc("1117500123"));
        var r = new TerceroRequest("CONTRATISTA", "NATURAL", "CC", "1117500123", null, "Juan P. Pérez", false, null, null, null, null, null);
        assertEquals("CONTRATISTA", s.actualizar(t.getId(), r).getClase());
    }

    @Test
    void personaDeOtroClubSeRechaza() {
        var r = new TerceroRequest("EMPLEADO", "NATURAL", "CC", "1117500123", null, "Juan Pérez", false, null, null, null, 77, null);
        assertThrows(IllegalArgumentException.class, () -> s.crear(r));
        g.personasDelClub.add(77);
        assertEquals(77, s.crear(r).getPersonaId());
    }

    @Test
    void validacionesBasicas() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(new TerceroRequest("XX", "NATURAL", "CC", "12345", null, "Juan", false, null, null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new TerceroRequest("OTRO", "NATURAL", "CC", "12345", null, "Jo", false, null, null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new TerceroRequest("OTRO", "NATURAL", "CC", "12345", null, "Juan", false, "no-es-correo", null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new TerceroRequest("OTRO", "NATURAL", "CC", "12 345!", null, "Juan", false, null, null, null, null, null)));
    }

    @Test
    void sePuedeDesactivarYReactivar() {
        var t = s.crear(cc("1117500123"));
        var r = new TerceroRequest("PROVEEDOR", "NATURAL", "CC", "1117500123", null, "Juan Pérez", false, null, null, null, null, false);
        assertFalse(s.actualizar(t.getId(), r).getActivo());
    }
}
