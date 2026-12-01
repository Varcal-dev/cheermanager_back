package com.varcal.cheermanager.Service.Inventario;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.varcal.cheermanager.DTO.Inventario.MovimientoInventarioDTO;
import com.varcal.cheermanager.DTO.Inventario.VentaDTO;
import com.varcal.cheermanager.DTO.Inventario.VentaResponseDTO;
import com.varcal.cheermanager.Models.Financiero.EstadoPago;
import com.varcal.cheermanager.Models.Financiero.Factura;
import com.varcal.cheermanager.Models.Financiero.MetodoPago;
import com.varcal.cheermanager.Models.Financiero.TipoPago;
import com.varcal.cheermanager.Models.Personas.Persona;
import com.varcal.cheermanager.Models.Inventario.Producto;
import com.varcal.cheermanager.Models.Inventario.ProductoVariante;
import com.varcal.cheermanager.Models.Inventario.Venta;
import com.varcal.cheermanager.Models.Inventario.MovimientoInventario;
import com.varcal.cheermanager.repository.Financiero.MetodoPagoRepository;
import com.varcal.cheermanager.repository.Financiero.TipoPagoRepository;
import com.varcal.cheermanager.repository.Inventario.ProductoVarianteRepository;
import com.varcal.cheermanager.repository.Inventario.VentaRepository;
import com.varcal.cheermanager.testsupport.Fakes;
import com.varcal.cheermanager.testsupport.Fakes.Repo;
import com.varcal.cheermanager.testsupport.MundoFinanciero;

/** Ventas de tienda: factura + pago de contado, y anulacion que reversa stock y cobro. Sin base de datos. */
class VentaServiceTest {

    /** Inventario falso: aplica la entrada/salida al stock de la variante y deja el registro de movimientos. */
    static class InventarioFalso extends MovimientoInventarioService {
        final List<String> movimientos = new ArrayList<>();
        final List<ProductoVariante> variantes;
        InventarioFalso(List<ProductoVariante> variantes) { this.variantes = variantes; }
        @Override
        public MovimientoInventario registrar(MovimientoInventarioDTO dto) {
            ProductoVariante v = variantes.stream().filter(x -> x.getId().equals(dto.getProductoVarianteId())).findFirst().get();
            int delta = "entrada".equals(dto.getTipo()) ? dto.getCantidad() : -dto.getCantidad();
            if (v.getStockActual() + delta < 0) throw new RuntimeException("Stock insuficiente para " + v.getSkuVariante());
            v.setStockActual(v.getStockActual() + delta);
            movimientos.add(dto.getTipo() + ":" + v.getId() + ":" + dto.getCantidad());
            return null;
        }
    }

    static class Tienda {
        final MundoFinanciero w = new MundoFinanciero();
        final List<Venta> ventas = new ArrayList<>();
        final List<ProductoVariante> variantes = new ArrayList<>();
        final InventarioFalso inventario;
        final VentaService servicio = new VentaService();
        int seq = 1;
        int seqPersona = 100;
        /** Fichas por documento (las del club tienen deportista) y las que ya son deportista. */
        final java.util.Map<String, Persona> porDocumento = new java.util.HashMap<>();
        final java.util.Set<Integer> deportistas = new java.util.HashSet<>();
        final List<Persona> personasCreadas = new ArrayList<>();

        Tienda() {
            com.varcal.cheermanager.Tenant.TenantContext.set(2);
            variantes.add(variante(1, "UNI-S", "35000", 10, true));   // uniforme: controla stock
            variantes.add(variante(2, "LAZO", "5000", 0, false));     // servicio/lazo: no controla stock
            inventario = new InventarioFalso(variantes);
            w.persona(1, "Ana");

            Repo ventaRepo = new Repo()
                    .on("save", a -> {
                        Venta v = (Venta) a[0];
                        if (v.getId() == null) { v.setId(seq++); ventas.add(v); }
                        return v;
                    })
                    .on("findById", a -> ventas.stream().filter(v -> v.getId().equals(a[0])).findFirst())
                    .on("findByIdForUpdate", a -> ventas.stream().filter(v -> v.getId().equals(a[0])).findFirst());
            Repo varianteRepo = new Repo().on("findById",
                    a -> variantes.stream().filter(v -> v.getId().equals(a[0])).findFirst());
            Repo metodoRepo = new Repo().on("findAll", a -> {
                MetodoPago m = new MetodoPago(); m.setId(1); m.setMetodo("Efectivo");
                MetodoPago t = new MetodoPago(); t.setId(2); t.setMetodo("Transferencia bancaria");
                return List.of(m, t);
            });
            Repo tipoRepo = new Repo().on("findAll", a -> {
                TipoPago t = new TipoPago(); t.setId(9); t.setTipo("Producto de tienda");
                return List.of(t);
            });
            Fakes.inyectar(servicio, "ventaRepository", Fakes.proxy(VentaRepository.class, ventaRepo));
            Fakes.inyectar(servicio, "productoVarianteRepository", Fakes.proxy(ProductoVarianteRepository.class, varianteRepo));
            Repo personaRepo = new Repo()
                    .on("findById", a -> Optional.ofNullable(w.personas.get((Integer) a[0])))
                    .on("findByNumeroDocumento", a -> Optional.ofNullable(porDocumento.get((String) a[0])))
                    .on("save", a -> {
                        Persona p = (Persona) a[0];
                        if (p.getId() == null) {
                            p.setId(seqPersona++);
                            w.personas.put(p.getId(), p);
                            porDocumento.put(p.getNumeroDocumento(), p);
                            personasCreadas.add(p);
                        }
                        return p;
                    });
            var personaRepoProxy = Fakes.proxy(com.varcal.cheermanager.repository.Personas.PersonaRepository.class, personaRepo);
            var deportistaRepo = Fakes.proxy(com.varcal.cheermanager.repository.Personas.DeportistaRepository.class,
                    new Repo().on("findByPersonaId", a -> deportistas.contains(a[0]) ? Optional.of(new com.varcal.cheermanager.Models.Personas.Deportista()) : Optional.empty()));
            var entrenadorRepo = Fakes.proxy(com.varcal.cheermanager.repository.Personas.EntrenadorRepository.class,
                    new Repo().on("existsByPersonaId", a -> false));
            var usuarioRepo = Fakes.proxy(com.varcal.cheermanager.repository.Auth.UserRepository.class,
                    new Repo().on("contarPorPersona", a -> 0L));
            Fakes.inyectar(servicio, "personaRepository", personaRepoProxy);
            Fakes.inyectar(servicio, "vinculos", new com.varcal.cheermanager.Service.Persona.VinculosPersonaService(
                    personaRepoProxy, deportistaRepo, entrenadorRepo, usuarioRepo));
            Fakes.inyectar(servicio, "facturaRepository", w.facturaRepository);
            Fakes.inyectar(servicio, "facturaService", w.facturaService);
            Fakes.inyectar(servicio, "pagoService", w.pagoService);
            Fakes.inyectar(servicio, "metodoPagoRepository", Fakes.proxy(MetodoPagoRepository.class, metodoRepo));
            Fakes.inyectar(servicio, "tipoPagoRepository", Fakes.proxy(TipoPagoRepository.class, tipoRepo));
            Fakes.inyectar(servicio, "movimientoInventarioService", inventario);
            Fakes.inyectar(servicio, "cajaService", w.cajaService);
        }

        static ProductoVariante variante(int id, String sku, String precio, int stock, boolean controla) {
            Producto p = new Producto();
            p.setNombre("Producto " + sku);
            p.setRequiereControlStock(controla);
            ProductoVariante v = new ProductoVariante();
            v.setId(id);
            v.setSkuVariante(sku);
            v.setProducto(p);
            v.setPrecioVenta(new BigDecimal(precio));
            v.setStockActual(stock);
            return v;
        }

        VentaDTO ventaAExterno(String metodo, int... varianteYCantidad) {
            return ventaAExternoDoc("1117500", metodo, varianteYCantidad);
        }

        VentaDTO ventaAExternoDoc(String documento, String metodo, int... varianteYCantidad) {
            VentaDTO d = ventaAPersona(null, varianteYCantidad);
            d.setPersonaId(null);
            VentaDTO.CompradorExterno c = new VentaDTO.CompradorExterno();
            c.setNombres("Visi");
            c.setApellidos("Tante");
            c.setTipoDocumento("cc");
            c.setNumeroDocumento(documento);
            c.setContacto("3001112233");
            d.setCompradorExterno(c);
            d.setMetodoPago(metodo);
            return d;
        }

        VentaDTO ventaAPersona(Boolean pagada, int... varianteYCantidad) {
            VentaDTO d = new VentaDTO();
            d.setPersonaId(1);
            d.setMetodoPago("Efectivo");
            d.setPagada(pagada);
            List<VentaDTO.ItemVentaDTO> items = new ArrayList<>();
            for (int i = 0; i < varianteYCantidad.length; i += 2) {
                VentaDTO.ItemVentaDTO it = new VentaDTO.ItemVentaDTO();
                it.setProductoVarianteId(varianteYCantidad[i]);
                it.setCantidad(varianteYCantidad[i + 1]);
                items.add(it);
            }
            d.setItems(items);
            return d;
        }
    }

    @Test
    void ventaDeContadoACliente_creaFacturaYPagoYBajaStock() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(null, 1, 2, 2, 1)); // 2x35000 + 1x5000
        assertTrue(Fakes.igual("75000", r.getTotal()));
        assertEquals(8, (int) t.variantes.get(0).getStockActual());
        assertEquals(0, (int) t.variantes.get(1).getStockActual()); // no controla stock: no se mueve
        assertEquals(1, t.inventario.movimientos.size());

        Factura f = t.w.facturas.get(0);
        assertEquals("TIENDA", f.getConcepto());
        assertTrue(f.getNumeroFactura().startsWith("FAC-VTA-"));
        assertEquals(1, t.w.pagos.size());
        assertEquals(EstadoPago.Pagado, t.w.pagos.get(0).getEstado());
        assertEquals("PAGADA", t.w.facturaService.toResponseDTO(f).getEstadoCuenta());
    }

    @Test
    void pagadaFalseDejaLaFacturaPendienteSinPago() {
        Tienda t = new Tienda();
        t.servicio.registrar(t.ventaAPersona(false, 1, 1));
        assertEquals(0, t.w.pagos.size());
        assertEquals("PENDIENTE", t.w.facturaService.toResponseDTO(t.w.facturas.get(0)).getEstadoCuenta());
    }

    @Test
    void compradorExternoNuevoCreaPersonaFacturaYPago() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAExterno("Efectivo", 1, 2)); // 70000
        assertEquals(1, t.personasCreadas.size());
        Persona p = t.personasCreadas.get(0);
        assertEquals("Visi", p.getNombre());
        assertEquals("CC", p.getTipoDocumento());
        assertEquals("1117500", p.getNumeroDocumento());

        assertNotNull(r.getFacturaId());
        assertTrue(r.getCompradorExterno());
        assertEquals("Visi Tante", r.getNombreComprador());
        assertEquals("CC 1117500", r.getDocumentoComprador());
        assertEquals(p.getId(), r.getPersonaId());
        Factura f = t.w.facturas.get(0);
        assertEquals(p, f.getPersona());
        assertEquals("PAGADA", t.w.facturaService.toResponseDTO(f).getEstadoCuenta());
        assertEquals(1, t.w.pagos.size());
        assertEquals(EstadoPago.Pagado, t.w.pagos.get(0).getEstado());
        assertEquals("3001112233", t.ventas.get(0).getContactoCompradorExterno());
    }

    @Test
    void compradorExternoQueRepiteDocumentoUsaLaMismaFichaSinCambiarla() {
        Tienda t = new Tienda();
        t.servicio.registrar(t.ventaAExterno("Efectivo", 1, 1));
        VentaDTO otra = t.ventaAExterno("Efectivo", 1, 1);
        otra.getCompradorExterno().setNombres("Otro");
        otra.getCompradorExterno().setNumeroDocumento("1.117.500"); // mismo documento con puntos
        VentaResponseDTO r = t.servicio.registrar(otra);

        assertEquals(1, t.personasCreadas.size());
        assertEquals("Visi", t.personasCreadas.get(0).getNombre(), "no se pisan los datos de la ficha");
        assertEquals("Visi Tante", r.getNombreComprador());
        assertEquals(2, t.w.facturas.size());
    }

    @Test
    void documentoDeUnDeportistaDejaLaVentaComoDelClub() {
        Tienda t = new Tienda();
        Persona deportista = t.w.persona(7, "Luisa");
        deportista.setNumeroDocumento("555");
        t.porDocumento.put("555", deportista);
        t.deportistas.add(7);

        VentaResponseDTO r = t.servicio.registrar(t.ventaAExternoDoc("555", "Efectivo", 1, 1));

        assertEquals(0, t.personasCreadas.size());
        assertFalse(r.getCompradorExterno());
        assertEquals("Luisa Prueba", r.getNombreComprador());
        assertEquals(deportista, t.w.facturas.get(0).getPersona());
        assertNull(t.ventas.get(0).getNombreCompradorExterno());
    }

    @Test
    void cobrarAUnExternoSinCajaAbiertaNoCreaNiLaPersona() {
        Tienda t = new Tienda();
        t.w.diasCerrados.add(hoy());
        assertThrows(IllegalStateException.class, () -> t.servicio.registrar(t.ventaAExterno("Efectivo", 1, 1)));
        assertEquals(0, t.personasCreadas.size());
        assertNadaCambio(t);
        assertEquals(0, t.w.facturas.size());
    }

    @Test
    void buscarCompradorDiceDeQuienEsElDocumento() {
        Tienda t = new Tienda();
        assertFalse(t.servicio.buscarComprador("999").encontrado());
        t.servicio.registrar(t.ventaAExterno("Efectivo", 1, 1));
        var c = t.servicio.buscarComprador("1117500");
        assertTrue(c.encontrado());
        assertFalse(c.delClub());
        assertEquals("Visi", c.nombres());
    }

    @Test
    void anularVentaAExternoConFacturaAnulaPagoYFacturaSinExigirLaCaja() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAExterno("Efectivo", 1, 3));
        assertTrue(t.servicio.anular(r.getId(), "Cliente devolvio todo").getAnulada());
        assertEquals(10, (int) t.variantes.get(0).getStockActual());
        assertEquals(EstadoPago.Anulado, t.w.pagos.get(0).getEstado());
        assertTrue(t.w.facturas.get(0).getAnulada());
    }

    @Test
    void validaCompradorItemsCantidadYMetodoDePago() {
        Tienda t = new Tienda();
        VentaDTO ambos = t.ventaAPersona(null, 1, 1);
        ambos.setCompradorExterno(new VentaDTO.CompradorExterno());
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(ambos));
        VentaDTO ninguno = t.ventaAPersona(null, 1, 1);
        ninguno.setPersonaId(null);
        ninguno.setCompradorExterno(null);
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(ninguno));
        VentaDTO sinItems = t.ventaAPersona(null);
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(sinItems));
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(t.ventaAPersona(null, 1, 0)));
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(t.ventaAPersona(null, 99, 1)));
        VentaDTO metodoMalo = t.ventaAPersona(null, 1, 1);
        metodoMalo.setMetodoPago("Trueque");
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(metodoMalo));
    }

    @Test
    void metodoDePagoSeReconocePorPrefijo() {
        Tienda t = new Tienda();
        VentaDTO d = t.ventaAPersona(null, 1, 1);
        d.setMetodoPago("transferencia");
        t.servicio.registrar(d);
        assertEquals(2, (int) t.w.pagos.get(0).getMetodoPago().getId());
    }

    @Test
    void stockInsuficienteFallaYNoSeCobraNada() {
        Tienda t = new Tienda();
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(t.ventaAPersona(null, 1, 11)));
        assertEquals(0, t.w.facturas.size());
        assertEquals(0, t.w.pagos.size());
        assertEquals(10, (int) t.variantes.get(0).getStockActual());
    }

    @Test
    void anularVentaDevuelveStockAnulaPagoYFactura() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(null, 1, 3));
        assertEquals(7, (int) t.variantes.get(0).getStockActual());

        VentaResponseDTO a = t.servicio.anular(r.getId(), "Cliente devolvio todo");
        assertTrue(a.getAnulada());
        assertEquals(10, (int) t.variantes.get(0).getStockActual());
        assertEquals(EstadoPago.Anulado, t.w.pagos.get(0).getEstado());
        assertTrue(t.w.facturas.get(0).getAnulada());
        assertEquals("ANULADA", t.w.facturaService.toResponseDTO(t.w.facturas.get(0)).getEstadoCuenta());
        // nada se borra
        assertEquals(1, t.w.facturas.size());
        assertEquals(1, t.w.pagos.size());
    }

    @Test
    void anularDosVecesNoDevuelveElStockDosVeces() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(null, 1, 3));
        t.servicio.anular(r.getId(), "Primera anulacion");
        assertThrows(RuntimeException.class, () -> t.servicio.anular(r.getId(), "Segunda anulacion"));
        assertEquals(10, (int) t.variantes.get(0).getStockActual());
        assertEquals(2, t.inventario.movimientos.size()); // una salida y una entrada
    }

    @Test
    void anularExigeMotivoYNoCambiaNada() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(null, 1, 3));
        assertThrows(RuntimeException.class, () -> t.servicio.anular(r.getId(), " "));
        assertThrows(RuntimeException.class, () -> t.servicio.anular(404, "No existe esa venta"));
        assertEquals(7, (int) t.variantes.get(0).getStockActual());
        assertEquals(EstadoPago.Pagado, t.w.pagos.get(0).getEstado());
    }

    @Test
    void ventaCargadaAUnaFacturaExistenteSeRechazaSinCambiarNada() {
        Tienda t = new Tienda();
        Factura ajena = t.w.factura(1, "90000", hoy().plusDays(3));
        VentaDTO d = t.ventaAPersona(null, 1, 1);
        d.setFacturaId(ajena.getId());
        RuntimeException e = assertThrows(RuntimeException.class, () -> t.servicio.registrar(d));
        assertTrue(e.getMessage().contains("factura existente"), e.getMessage());
        assertNadaCambio(t);
        assertTrue(Fakes.igual("90000", ajena.getTotal()));
    }

    @Test
    void anularVentaAntiguaCargadaAFacturaAjenaNoTocaEsaFactura() {
        Tienda t = new Tienda();
        // Venta guardada antes de F0-3: quedo colgada de una mensualidad.
        Factura ajena = t.w.factura(1, "90000", hoy().plusDays(3));
        ajena.setConcepto("MENSUALIDAD");
        ajena.setDescripcion("Mensualidad noviembre");
        Venta vieja = new Venta();
        vieja.setId(50);
        vieja.setFecha(hoy());
        vieja.setPersona(t.w.personas.get(1));
        vieja.setFactura(ajena);
        vieja.setTotal(new BigDecimal("35000"));
        t.ventas.add(vieja);
        t.w.diasCerrados.add(hoy()); // no es una venta a externo: no depende de la caja

        assertTrue(t.servicio.anular(50, "Venta cargada por error").getAnulada());
        assertFalse(Boolean.TRUE.equals(ajena.getAnulada()));
    }

    @Test
    void ventaAExternoGuardaElMetodoDelCatalogo() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAExterno("transferencia", 1, 1));
        assertEquals("Transferencia bancaria", r.getMetodoPago());
        assertEquals("Transferencia bancaria", t.ventas.get(0).getMetodoPago());
    }

    @Test
    void ventaAExternoExigeUnMetodoDelCatalogo() {
        Tienda t = new Tienda();
        for (String malo : new String[] { null, " ", "Trueque" }) {
            assertThrows(RuntimeException.class, () -> t.servicio.registrar(t.ventaAExterno(malo, 1, 1)),
                    String.valueOf(malo));
        }
        assertNadaCambio(t);
    }

    @Test
    void ventaAExternoNoSePuedeDejarPendiente() {
        Tienda t = new Tienda();
        VentaDTO d = t.ventaAExterno("Efectivo", 1, 1);
        d.setPagada(false);
        assertThrows(RuntimeException.class, () -> t.servicio.registrar(d));
        assertNadaCambio(t);
    }

    @Test
    void ventaAExternoExigeLaCajaDeHoyAbierta() {
        Tienda t = new Tienda();
        t.w.diasCerrados.add(hoy());
        assertThrows(IllegalStateException.class, () -> t.servicio.registrar(t.ventaAExterno("Efectivo", 1, 1)));
        assertNadaCambio(t);
    }

    @Test
    void anularVentaAntiguaAExternoSinFacturaExigeAbiertaLaCajaDeSuFecha() {
        Tienda t = new Tienda();
        // Venta a externo anterior a la factura: sin persona ni factura, su total entra directo a la caja.
        Venta vieja = new Venta();
        vieja.setId(60);
        vieja.setFecha(hoy().minusDays(3));
        vieja.setNombreCompradorExterno("Visitante");
        vieja.setTotal(new BigDecimal("70000"));
        t.ventas.add(vieja);
        t.w.diasCerrados.add(hoy().minusDays(3));

        assertThrows(IllegalStateException.class, () -> t.servicio.anular(60, "Cliente devolvio todo"));
        assertNotEquals(Boolean.TRUE, vieja.getAnulada());

        t.w.diasCerrados.clear(); // reabierta
        assertTrue(t.servicio.anular(60, "Cliente devolvio todo").getAnulada());
    }

    @Test
    void ventaACuentaDeUnMiembroSePuedeAnularAunqueLaCajaEsteCerrada() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(false, 1, 1)); // no entro dinero
        t.w.diasCerrados.add(hoy());
        assertTrue(t.servicio.anular(r.getId(), "Se cancela el pedido").getAnulada());
    }

    private static java.time.LocalDate hoy() {
        return com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy();
    }

    private static void assertNadaCambio(Tienda t) {
        assertEquals(0, t.ventas.size());
        assertEquals(0, t.inventario.movimientos.size());
        assertEquals(10, (int) t.variantes.get(0).getStockActual());
        assertEquals(0, t.w.pagos.size());
    }

    @Test
    void anularVentaConPagoParcialAnulaLosPagosPendientesTambien() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(false, 1, 1)); // a cuenta
        Factura f = t.w.facturas.get(0);
        t.w.pagoDirecto(f, "10000", EstadoPago.Pendiente, com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        t.servicio.anular(r.getId(), "Se cancela el pedido");
        assertEquals(EstadoPago.Anulado, t.w.pagos.get(0).getEstado());
        assertTrue(f.getAnulada());
    }

    @Test
    void anularVentaConUnPagoConciliadoNoCambiaNadaHastaQuitarLaConciliacion() {
        Tienda t = new Tienda();
        VentaDTO d = t.ventaAPersona(null, 1, 2);
        d.setMetodoPago("Transferencia");
        VentaResponseDTO r = t.servicio.registrar(d);
        t.w.pagos.get(0).setConciliadoEn(java.time.LocalDateTime.now());

        RuntimeException e = assertThrows(RuntimeException.class,
                () -> t.servicio.anular(r.getId(), "Cliente devolvio todo"));
        assertTrue(e.getMessage().contains("conciliado"), e.getMessage());
        assertEquals(8, (int) t.variantes.get(0).getStockActual());
        assertEquals(1, t.inventario.movimientos.size()); // solo la salida de la venta
        assertEquals(EstadoPago.Pagado, t.w.pagos.get(0).getEstado());
        assertFalse(t.w.facturas.get(0).getAnulada());
        assertNotEquals(Boolean.TRUE, t.ventas.get(0).getAnulada());

        t.w.pagos.get(0).setConciliadoEn(null);
        assertTrue(t.servicio.anular(r.getId(), "Cliente devolvio todo").getAnulada());
        assertEquals(10, (int) t.variantes.get(0).getStockActual());
    }

    @Test
    void anularVentaBloqueaLaFacturaAntesDeLeerSusPagos() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(null, 1, 1));
        t.w.bitacora.clear();
        t.servicio.anular(r.getId(), "Cliente devolvio todo");
        int facturaId = t.w.facturas.get(0).getId();
        assertEquals("bloquear factura " + facturaId, t.w.bitacora.get(0), t.w.bitacora.toString());
        // y la lectura de los pagos si ocurrio (despues): sin ella la comprobacion de arriba no probaria nada
        assertTrue(t.w.bitacora.contains("leer pagos de factura " + facturaId), t.w.bitacora.toString());
    }

    @Test
    void anularConCajaCerradaDelPagoBloqueaTodaLaAnulacion() {
        Tienda t = new Tienda();
        VentaResponseDTO r = t.servicio.registrar(t.ventaAPersona(null, 1, 2));
        t.w.diasCerrados.add(com.varcal.cheermanager.Service.Clubes.SuscripcionService.hoy());
        assertThrows(IllegalStateException.class, () -> t.servicio.anular(r.getId(), "Fuera de tiempo"));
        // nada quedo a medias
        assertEquals(8, (int) t.variantes.get(0).getStockActual());
        assertEquals(EstadoPago.Pagado, t.w.pagos.get(0).getEstado());
        assertFalse(t.w.facturas.get(0).getAnulada());
    }
}
