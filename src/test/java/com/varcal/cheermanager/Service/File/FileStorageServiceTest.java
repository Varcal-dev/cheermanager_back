package com.varcal.cheermanager.Service.File;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

/** S-3: el formato de la foto sale de sus bytes, y las rutas nunca salen del directorio de uploads. */
class FileStorageServiceTest {

    @TempDir
    Path uploads;

    FileStorageService servicio;

    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};
    static final byte[] GIF = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
    static final byte[] WEBP = "RIFF\u0010\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);

    @BeforeEach
    void setUp() {
        servicio = new FileStorageService();
        ReflectionTestUtils.setField(servicio, "uploadDir", uploads.toString());
    }

    private static MockMultipartFile archivo(String nombre, String tipo, byte[] bytes) {
        return new MockMultipartFile("archivo", nombre, tipo, bytes);
    }

    private long archivosEnUploads() throws IOException {
        try (Stream<Path> s = Files.walk(uploads)) {
            return s.filter(Files::isRegularFile).count();
        }
    }

    @Test
    void cadaFormatoValidoSeAceptaYLaExtensionSaleDeLosBytes() throws Exception {
        assertTrue(servicio.guardarFoto(archivo("a.png", "image/jpeg", JPEG), "deportistas").endsWith(".jpg"));
        assertTrue(servicio.guardarFoto(archivo("a.jpg", "image/png", PNG), "deportistas").endsWith(".png"));
        assertTrue(servicio.guardarFoto(archivo("a.jpg", "image/gif", GIF), "deportistas").endsWith(".gif"));
        assertTrue(servicio.guardarFoto(archivo("a.jpg", "image/webp", WEBP), "deportistas").endsWith(".webp"));
    }

    @Test
    void elNombreOriginalDelClienteNoDecideLaExtension() throws Exception {
        String ruta = servicio.guardarFoto(archivo("foto.html", "image/jpeg", JPEG), "deportistas");
        assertTrue(ruta.startsWith("deportistas/"));
        assertTrue(ruta.endsWith(".jpg"), "se esperaba .jpg y fue: " + ruta);
        assertFalse(ruta.contains("html"));
        assertTrue(Files.exists(uploads.resolve(ruta)));
    }

    @Test
    void contenidoQueNoEsUnaImagenSeRechazaAunqueDeclareUnTipoPermitido() throws Exception {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> servicio.guardarFoto(archivo("foto.jpg", "image/png", html), "deportistas"));
        assertTrue(e.getMessage().contains("no es una imagen"));
        assertEquals(0, archivosEnUploads(), "no debe quedar nada en disco");
    }

    @Test
    void siguenRechazandoseVaciosTiposNoPermitidosYArchivosGrandes() throws Exception {
        assertThrows(RuntimeException.class,
                () -> servicio.guardarFoto(archivo("a.jpg", "image/jpeg", new byte[0]), "deportistas"));
        assertThrows(RuntimeException.class,
                () -> servicio.guardarFoto(archivo("a.pdf", "application/pdf", JPEG), "deportistas"));
        byte[] grande = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(JPEG, 0, grande, 0, JPEG.length);
        assertThrows(RuntimeException.class,
                () -> servicio.guardarFoto(archivo("a.jpg", "image/jpeg", grande), "deportistas"));
        assertEquals(0, archivosEnUploads());
    }

    @Test
    void guardarYDescargarFuncionanConLaRutaDevuelta() throws Exception {
        String ruta = servicio.guardarFoto(archivo("a.jpg", "image/jpeg", JPEG), "deportistas");
        assertArrayEquals(JPEG, servicio.descargarFoto(ruta));
        servicio.eliminarFoto(ruta);
        assertEquals(0, archivosEnUploads());
        servicio.eliminarFoto(ruta); // borrar algo que ya no existe no falla
    }

    @Test
    void lasRutasQueSalenDeUploadsSeRechazan() throws Exception {
        Path fuera = Files.createTempFile("secreto", ".txt");
        try {
            String relativa = uploads.relativize(fuera).toString();
            assertThrows(RuntimeException.class, () -> servicio.descargarFoto("../" + fuera.getFileName()));
            assertThrows(RuntimeException.class, () -> servicio.descargarFoto(relativa));
            assertThrows(RuntimeException.class, () -> servicio.descargarFoto(fuera.toAbsolutePath().toString()));
            assertThrows(RuntimeException.class, () -> servicio.eliminarFoto("../" + fuera.getFileName()));
            assertThrows(RuntimeException.class, () -> servicio.eliminarFoto(fuera.toAbsolutePath().toString()));
            assertTrue(Files.exists(fuera), "el archivo externo no debe borrarse");
            assertThrows(RuntimeException.class, () -> servicio.descargarFoto("."));
        } finally {
            Files.deleteIfExists(fuera);
        }
    }

    @Test
    void laCarpetaDeDestinoTampocoPuedeSalirDeUploads() {
        assertThrows(RuntimeException.class,
                () -> servicio.guardarFoto(archivo("a.jpg", "image/jpeg", JPEG), "../fuera"));
    }
}
