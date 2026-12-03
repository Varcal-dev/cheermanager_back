package com.varcal.cheermanager.Service.Gastos;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.Service.Gastos.CategoriaGastoService.CategoriaRequest;

class CategoriaGastoServiceTest {
    private final GastosFalsos g = new GastosFalsos();
    private final CategoriaGastoService s = new CategoriaGastoService(g.categoriaRepo);

    @Test
    void siembraLaListaBaseActivaYSinPadre() {
        s.sembrarPorDefecto();
        assertEquals(CategoriaGastoService.BASE.size(), g.categorias.size());
        assertTrue(g.categorias.stream().allMatch(c -> c.getActiva() && c.getPadreId() == null));
        assertTrue(g.categorias.stream().anyMatch(c -> c.getNombre().equals("Arrendamiento")));
    }

    @Test
    void soloUnNivelDeSubcategorias() {
        var padre = s.crear(new CategoriaRequest("Eventos", null, "5105", null));
        var hija = s.crear(new CategoriaRequest("Torneos", padre.getId(), null, null));
        var ex = assertThrows(IllegalArgumentException.class, () -> s.crear(new CategoriaRequest("Inscripciones", hija.getId(), null, null)));
        assertTrue(ex.getMessage().contains("un nivel"));
    }

    @Test
    void nombreUnicoSinImportarMayusculas() {
        s.crear(new CategoriaRequest("Eventos", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CategoriaRequest("EVENTOS", null, null, null)));
        g.club = 2;
        assertDoesNotThrow(() -> s.crear(new CategoriaRequest("Eventos", null, null, null)));
    }

    @Test
    void noSeDesactivaUnPadreConHijasActivas() {
        var padre = s.crear(new CategoriaRequest("Eventos", null, null, null));
        var hija = s.crear(new CategoriaRequest("Torneos", padre.getId(), null, null));
        var ex = assertThrows(IllegalArgumentException.class,
                () -> s.actualizar(padre.getId(), new CategoriaRequest("Eventos", null, null, false)));
        assertTrue(ex.getMessage().contains("subcategorías"));
        s.actualizar(hija.getId(), new CategoriaRequest("Torneos", padre.getId(), null, false));
        assertFalse(s.actualizar(padre.getId(), new CategoriaRequest("Eventos", null, null, false)).getActiva());
    }

    @Test
    void unPadreConHijasNoPasaASerHija() {
        var a = s.crear(new CategoriaRequest("A", null, null, null));
        var b = s.crear(new CategoriaRequest("B", null, null, null));
        s.crear(new CategoriaRequest("A1", a.getId(), null, null));
        assertThrows(IllegalArgumentException.class, () -> s.actualizar(a.getId(), new CategoriaRequest("A", b.getId(), null, null)));
    }

    @Test
    void codigoContableValidado() {
        assertThrows(IllegalArgumentException.class, () -> s.crear(new CategoriaRequest("X", null, "5105 !!", null)));
        assertEquals("5105.05", s.crear(new CategoriaRequest("Y", null, " 5105.05 ", null)).getCodigoContable());
    }
}
