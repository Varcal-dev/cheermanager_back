package com.varcal.cheermanager.Service.Gastos;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import jakarta.persistence.EntityNotFoundException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import com.varcal.cheermanager.Models.Gastos.Soporte;
import com.varcal.cheermanager.Models.Gastos.Tercero;
import com.varcal.cheermanager.Service.File.FileStorageService;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.testsupport.Fakes;

class SoporteServiceTest {
    private GastosFalsos g;
    private SoporteService s;
    private Path dir;
    private Integer terceroId;

    @BeforeEach
    void preparar() throws Exception {
        dir = Files.createTempDirectory("soportes-test");
        FileStorageService archivos = new FileStorageService();
        Fakes.inyectar(archivos, "uploadDir", dir.toString());
        g = new GastosFalsos();
        s = new SoporteService(g.soporteRepo, g.terceroRepo, g.movimientoRepo, g.obligacionRepoSimple, archivos);
        TenantContext.set(1);
        Tercero t = new Tercero();
        t.setNombre("Proveedor");
        t.setActivo(true);
        terceroId = g.terceroRepo.save(t).getId();
    }

    @AfterEach
    void limpiar() throws Exception {
        TenantContext.set(null);
        try (var w = Files.walk(dir)) {
            w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static MultipartFile archivo(String nombre, byte[] bytes) {
        return new MockMultipartFile("archivo", nombre, "application/pdf", bytes) {
            public String getName() { return "archivo"; }
            public String getOriginalFilename() { return nombre; }
            public String getContentType() { return "application/pdf"; }
            public boolean isEmpty() { return bytes.length == 0; }
            public long getSize() { return bytes.length; }
            public byte[] getBytes() { return bytes; }
            public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(bytes); }
        };
    }

    private static byte[] pdf(String extra) {
        return ("%PDF-1.4\n" + extra).getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] png() {
        return new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3 };
    }

    private static byte[] jpg() {
        return new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3 };
    }

    @Test
    void aceptaPdfPngYJpegReales() {
        assertEquals("application/pdf", s.subir("TERCERO", terceroId, archivo("rut.pdf", pdf("a"))).getTipoMime());
        assertEquals("image/png", s.subir("TERCERO", terceroId, archivo("foto.png", png())).getTipoMime());
        assertEquals("image/jpeg", s.subir("TERCERO", terceroId, archivo("foto.jpg", jpg())).getTipoMime());
    }

    @Test
    void rechazaEjecutableRenombradoComoPdf() {
        byte[] exe = "MZ\u0090\u0000\u0003\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1);
        var ex = assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("factura.pdf", exe)));
        assertTrue(ex.getMessage().contains("Formato no permitido"));
    }

    @Test
    void rechazaHtmlYGifYVacio() {
        assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("a.pdf", "<html><script>1</script>".getBytes())));
        assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("a.gif", "GIF89a....".getBytes())));
        assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("a.pdf", new byte[0])));
    }

    @Test
    void rechazaMasDeCincoMegas() {
        byte[] grande = Arrays.copyOf(pdf(""), 5 * 1024 * 1024 + 1);
        var ex = assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("a.pdf", grande)));
        assertTrue(ex.getMessage().contains("5 MB"));
    }

    @Test
    void rechazaDuplicadoVigentePeroPermiteSiSeRetiro() {
        var primero = s.subir("TERCERO", terceroId, archivo("a.pdf", pdf("igual")));
        assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("b.pdf", pdf("igual"))));
        s.retirar(primero.getId(), "Archivo equivocado");
        assertDoesNotThrow(() -> s.subir("TERCERO", terceroId, archivo("c.pdf", pdf("igual"))));
    }

    @Test
    void guardaHashCorrectoYRutaSinNombreDelCliente() throws Exception {
        byte[] bytes = pdf("contenido");
        var so = s.subir("TERCERO", terceroId, archivo("../../etc/passwd.pdf", bytes));
        assertEquals(SoporteService.sha256(bytes), so.getSha256());
        assertEquals("passwd.pdf", so.getNombreOriginal());
        assertTrue(so.getRuta().startsWith("clubs/1/soportes/"));
        assertFalse(so.getRuta().contains("passwd"));
        assertTrue(Files.exists(dir.resolve(so.getRuta())));
    }

    @Test
    void descargaDevuelveLosMismosBytes() {
        byte[] bytes = pdf("hola");
        var so = s.subir("TERCERO", terceroId, archivo("a.pdf", bytes));
        assertArrayEquals(bytes, s.descargar(so.getId()).contenido());
    }

    @Test
    void otroClubNoPuedeDescargarNiRetirar() {
        var so = s.subir("TERCERO", terceroId, archivo("a.pdf", pdf("secreto")));
        g.club = 2;
        assertThrows(EntityNotFoundException.class, () -> s.descargar(so.getId()));
        assertThrows(EntityNotFoundException.class, () -> s.retirar(so.getId(), "intento de otro club"));
        assertTrue(s.listar("TERCERO", terceroId).isEmpty());
    }

    @Test
    void archivoAlteradoEnDiscoSeDetecta() throws Exception {
        var so = s.subir("TERCERO", terceroId, archivo("a.pdf", pdf("original")));
        Files.write(dir.resolve(so.getRuta()), pdf("manipulado"));
        assertThrows(IllegalStateException.class, () -> s.descargar(so.getId()));
    }

    @Test
    void rutaCorruptaConSaltoDeDirectorioNoSeLee() {
        var so = s.subir("TERCERO", terceroId, archivo("a.pdf", pdf("x")));
        so.setRuta("../../../etc/passwd");
        assertThrows(RuntimeException.class, () -> s.descargar(so.getId()));
    }

    @Test
    void retiradoQuedaEnElHistorialConMotivo() {
        var so = s.subir("TERCERO", terceroId, archivo("a.pdf", pdf("x")));
        s.retirar(so.getId(), "Soporte ilegible");
        var lista = s.listar("TERCERO", terceroId);
        assertEquals(1, lista.size());
        assertTrue(lista.get(0).getRetirado());
        assertEquals("Soporte ilegible", lista.get(0).getMotivoRetiro());
        assertThrows(IllegalArgumentException.class, () -> s.retirar(so.getId(), "otra vez"));
        assertThrows(RuntimeException.class, () -> s.retirar(so.getId(), " "));
    }

    @Test
    void exigeQueElRegistroExistaEnElClub() {
        assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", 999, archivo("a.pdf", pdf("x"))));
        assertThrows(IllegalArgumentException.class, () -> s.subir("MOVIMIENTO", 5, archivo("a.pdf", pdf("x"))));
        g.movimientosDelClub.add(5);
        assertDoesNotThrow(() -> s.subir("MOVIMIENTO", 5, archivo("a.pdf", pdf("x"))));
        assertThrows(IllegalArgumentException.class, () -> s.subir("OTRO", 1, archivo("a.pdf", pdf("x"))));
        assertThrows(IllegalArgumentException.class, () -> s.subir("OBLIGACION", 8, archivo("a.pdf", pdf("o"))));
        g.obligacionesDelClub.add(8);
        assertDoesNotThrow(() -> s.subir("OBLIGACION", 8, archivo("a.pdf", pdf("o"))));
    }

    @Test
    void maximoDeDiezVigentes() {
        for (int i = 0; i < 10; i++) s.subir("TERCERO", terceroId, archivo("a" + i + ".pdf", pdf("n" + i)));
        assertThrows(IllegalArgumentException.class, () -> s.subir("TERCERO", terceroId, archivo("z.pdf", pdf("z"))));
    }

    @Test
    void siFallaLaBaseElArchivoSeBorra() throws Exception {
        var repoMalo = Fakes.proxy(com.varcal.cheermanager.repository.Gastos.SoporteRepository.class, new Fakes.Repo()
                .on("findByEntidadTipoAndEntidadIdOrderByIdDesc", a -> java.util.List.of())
                .on("saveAndFlush", a -> { throw new IllegalStateException("BD caída"); }));
        FileStorageService archivos = new FileStorageService();
        Fakes.inyectar(archivos, "uploadDir", dir.toString());
        var malo = new SoporteService(repoMalo, g.terceroRepo, g.movimientoRepo, g.obligacionRepoSimple, archivos);
        assertThrows(IllegalStateException.class, () -> malo.subir("TERCERO", terceroId, archivo("a.pdf", pdf("x"))));
        try (var w = Files.walk(dir.resolve("clubs"))) {
            assertEquals(0, w.filter(Files::isRegularFile).count());
        }
    }
}
