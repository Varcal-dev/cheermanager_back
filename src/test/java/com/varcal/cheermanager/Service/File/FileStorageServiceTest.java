package com.varcal.cheermanager.Service.File;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Fotos de perfil: solo JPEG y PNG, el formato sale de los bytes (S-3) y la imagen se recodifica sin metadatos (S-3b: EXIF,
 * GPS, texto incrustado), aplicando antes la orientacion EXIF para que las fotos verticales no queden de lado.
 */
class FileStorageServiceTest {

    @TempDir
    Path uploads;

    FileStorageService servicio;

    static final String MARCA_GPS = "SECRETO-GPS-123";

    @BeforeEach
    void setUp() {
        servicio = new FileStorageService();
        ReflectionTestUtils.setField(servicio, "uploadDir", uploads.toString());
    }

    // ------------------------------------------------------------------ utilidades para fabricar imagenes reales

    /** Mitad izquierda roja, mitad derecha azul. */
    private static BufferedImage rojoYAzul(int ancho, int alto) {
        BufferedImage img = new BufferedImage(ancho, alto, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < alto; y++) {
            for (int x = 0; x < ancho; x++) {
                img.setRGB(x, y, x < ancho / 2 ? 0xFF0000 : 0x0000FF);
            }
        }
        return img;
    }

    private static byte[] codificar(BufferedImage img, String formato) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(img, formato, salida));
        return salida.toByteArray();
    }

    /** Inserta tras el SOI un segmento APP1 "Exif" con Orientation y una descripcion con MARCA_GPS (little endian). */
    private static byte[] conExif(byte[] jpeg, int orientacion) {
        byte[] texto = (MARCA_GPS + "\0").getBytes(StandardCharsets.US_ASCII);
        ByteBuffer tiff = ByteBuffer.allocate(38 + texto.length).order(ByteOrder.LITTLE_ENDIAN);
        tiff.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);          // cabecera TIFF, IFD0 en 8
        tiff.putShort((short) 2);                                                       // 2 entradas
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientacion).putShort((short) 0);
        tiff.putShort((short) 0x010E).putShort((short) 2).putInt(texto.length).putInt(38);
        tiff.putInt(0);                                                                 // sin mas IFD
        tiff.put(texto);
        byte[] datos = tiff.array();
        ByteBuffer app1 = ByteBuffer.allocate(4 + 6 + datos.length);
        app1.put((byte) 0xFF).put((byte) 0xE1).putShort((short) (2 + 6 + datos.length));
        app1.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII)).put(datos);
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(jpeg, 0, 2);
        r.writeBytes(app1.array());
        r.write(jpeg, 2, jpeg.length - 2);
        return r.toByteArray();
    }

    private static byte[] chunkPng(String tipo, byte[] datos) {
        ByteBuffer b = ByteBuffer.allocate(12 + datos.length);
        byte[] t = tipo.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(datos);
        b.putInt(datos.length).put(t).put(datos).putInt((int) crc.getValue());
        return b.array();
    }

    /** Inserta un chunk tEXt despues del IHDR (que ocupa 8 de firma + 25 bytes). */
    private static byte[] conTextoPng(byte[] png, String clave, String valor) {
        byte[] chunk = chunkPng("tEXt", (clave + "\0" + valor).getBytes(StandardCharsets.ISO_8859_1));
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(png, 0, 33);
        r.writeBytes(chunk);
        r.write(png, 33, png.length - 33);
        return r.toByteArray();
    }

    private static boolean contiene(byte[] datos, String aguja) {
        return new String(datos, StandardCharsets.ISO_8859_1).contains(aguja);
    }

    private static MockMultipartFile subida(String tipo, byte[] bytes) {
        return new MockMultipartFile("archivo", "foto", tipo, bytes);
    }

    private byte[] guardadoPor(String ruta) throws IOException {
        return Files.readAllBytes(uploads.resolve(ruta));
    }

    private static BufferedImage leer(byte[] bytes) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static boolean esRojo(int rgb) {
        return ((rgb >> 16) & 255) > 200 && ((rgb >> 8) & 255) < 60 && (rgb & 255) < 60;
    }

    private static boolean esAzul(int rgb) {
        return (rgb & 255) > 200 && ((rgb >> 16) & 255) < 60 && ((rgb >> 8) & 255) < 60;
    }

    private long archivosEnUploads() throws IOException {
        try (Stream<Path> s = Files.walk(uploads)) {
            return s.filter(Files::isRegularFile).count();
        }
    }

    // ------------------------------------------------------------------ formatos

    @Test
    void unJpegYUnPngValidosSeGuardanConSuExtensionDeLosBytes() throws Exception {
        String rutaJpg = servicio.guardarFoto(subida("image/png", codificar(rojoYAzul(40, 20), "jpg")), "deportistas");
        String rutaPng = servicio.guardarFoto(subida("image/jpeg", codificar(rojoYAzul(40, 20), "png")), "deportistas");
        assertTrue(rutaJpg.startsWith("deportistas/") && rutaJpg.endsWith(".jpg"), rutaJpg);
        assertTrue(rutaPng.endsWith(".png"), rutaPng);
        BufferedImage jpg = leer(guardadoPor(rutaJpg));
        assertEquals(40, jpg.getWidth());
        assertTrue(esRojo(jpg.getRGB(5, 10)) && esAzul(jpg.getRGB(35, 10)));
        BufferedImage png = leer(guardadoPor(rutaPng));
        assertTrue(esRojo(png.getRGB(5, 10)) && esAzul(png.getRGB(35, 10)));
    }

    @Test
    void gifYWebpYaNoSeAceptanNiPorContentTypeNiPorLosBytes() throws Exception {
        byte[] gif = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
        byte[] webp = "RIFF\u0010\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/gif", gif), "deportistas"))
                .getMessage().contains("JPEG o PNG"));
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/webp", webp), "deportistas"))
                .getMessage().contains("JPEG o PNG"));
        // con un Content-Type permitido, los bytes los delatan
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/jpeg", gif), "deportistas"))
                .getMessage().contains("GIF y WebP ya no"));
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/png", webp), "deportistas"))
                .getMessage().contains("GIF y WebP ya no"));
        assertEquals(0, archivosEnUploads());
    }

    @Test
    void contenidoQueNoEsUnaImagenSeRechazaAunqueDeclareUnTipoPermitido() throws Exception {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/png", html), "deportistas"))
                .getMessage().contains("no es una imagen"));
        // solo la firma de un JPEG: ya no basta, la imagen se decodifica
        byte[] firmaSola = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/jpeg", firmaSola), "deportistas"))
                .getMessage().contains("No se pudo leer"));
        // JPEG y PNG cortados a la mitad: no se guarda una foto a medias
        byte[] jpegCompleto = codificar(rojoYAzul(200, 200), "jpg");
        byte[] jpegCortado = java.util.Arrays.copyOf(jpegCompleto, jpegCompleto.length / 2);
        assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/jpeg", jpegCortado), "deportistas"));
        byte[] pngCompleto = codificar(rojoYAzul(200, 200), "png");
        byte[] pngCortado = java.util.Arrays.copyOf(pngCompleto, pngCompleto.length / 2);
        assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/png", pngCortado), "deportistas"));
        assertEquals(0, archivosEnUploads(), "no debe quedar nada en disco");
    }

    @Test
    void siguenRechazandoseVaciosTiposNoPermitidosYArchivosGrandes() throws Exception {
        byte[] jpeg = codificar(rojoYAzul(10, 10), "jpg");
        assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/jpeg", new byte[0]), "deportistas"));
        assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("application/pdf", jpeg), "deportistas"));
        byte[] grande = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(jpeg, 0, grande, 0, jpeg.length);
        assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/jpeg", grande), "deportistas"));
        assertEquals(0, archivosEnUploads());
    }

    @Test
    void unaImagenConDimensionesEnormesSeRechazaSinDecodificarla() throws Exception {
        // PNG de unos pocos bytes cuya cabecera declara 20000 x 20000 px: decodificarlo agotaria la memoria.
        ByteBuffer ihdr = ByteBuffer.allocate(13).putInt(20000).putInt(20000).put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        png.writeBytes(chunkPng("IHDR", ihdr.array()));
        png.writeBytes(chunkPng("IDAT", new byte[] {0x78, (byte) 0x9C, 0x63, 0, 0, 0, 1, 0, 1}));
        png.writeBytes(chunkPng("IEND", new byte[0]));
        assertTrue(assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/png", png.toByteArray()), "deportistas"))
                .getMessage().contains("demasiado grande"));
        assertEquals(0, archivosEnUploads());
    }

    // ------------------------------------------------------------------ metadatos

    @Test
    void elExifYElGpsDeUnJpegNoSeGuardan() throws Exception {
        byte[] original = conExif(codificar(rojoYAzul(40, 20), "jpg"), 1);
        assertTrue(contiene(original, "Exif") && contiene(original, MARCA_GPS), "el archivo de prueba debe traer el EXIF");

        byte[] guardado = guardadoPor(servicio.guardarFoto(subida("image/jpeg", original), "deportistas"));

        assertFalse(contiene(guardado, "Exif"));
        assertFalse(contiene(guardado, MARCA_GPS));
        assertEquals(40, leer(guardado).getWidth());
    }

    @Test
    void elTextoIncrustadoDeUnPngNoSeGuarda() throws Exception {
        byte[] original = conTextoPng(codificar(rojoYAzul(30, 10), "png"), "Autor", MARCA_GPS);
        assertTrue(contiene(original, "tEXt") && contiene(original, MARCA_GPS), "el archivo de prueba debe traer el texto");

        byte[] guardado = guardadoPor(servicio.guardarFoto(subida("image/png", original), "deportistas"));

        assertFalse(contiene(guardado, "tEXt"));
        assertFalse(contiene(guardado, MARCA_GPS));
        BufferedImage img = leer(guardado);
        assertTrue(esRojo(img.getRGB(3, 5)) && esAzul(img.getRGB(25, 5)));
    }

    // ------------------------------------------------------------------ orientacion

    /** Original 40x20: izquierda roja, derecha azul, con la orientacion EXIF indicada. Devuelve lo guardado, decodificado. */
    private BufferedImage guardarConOrientacion(int orientacion) throws Exception {
        byte[] jpeg = conExif(codificar(rojoYAzul(40, 20), "jpg"), orientacion);
        return leer(guardadoPor(servicio.guardarFoto(subida("image/jpeg", jpeg), "deportistas")));
    }

    @Test
    void lasFotosGiradasPorElExifQuedanDerechasAunSinElExif() throws Exception {
        BufferedImage normal = guardarConOrientacion(1);
        assertEquals(40, normal.getWidth());
        assertTrue(esRojo(normal.getRGB(5, 10)) && esAzul(normal.getRGB(35, 10)));

        BufferedImage vuelta = guardarConOrientacion(3); // 180 grados: la izquierda roja pasa a la derecha
        assertEquals(40, vuelta.getWidth());
        assertTrue(esAzul(vuelta.getRGB(5, 10)) && esRojo(vuelta.getRGB(35, 10)));

        BufferedImage derecha = guardarConOrientacion(6); // 90 a la derecha: la izquierda queda ARRIBA
        assertEquals(20, derecha.getWidth());
        assertEquals(40, derecha.getHeight());
        assertTrue(esRojo(derecha.getRGB(10, 5)) && esAzul(derecha.getRGB(10, 35)));

        BufferedImage izquierda = guardarConOrientacion(8); // 90 a la izquierda: la izquierda queda ABAJO
        assertEquals(20, izquierda.getWidth());
        assertEquals(40, izquierda.getHeight());
        assertTrue(esAzul(izquierda.getRGB(10, 5)) && esRojo(izquierda.getRGB(10, 35)));
    }

    @Test
    void unExifMalFormadoNoImpideGuardarLaFoto() throws Exception {
        byte[] jpeg = codificar(rojoYAzul(40, 20), "jpg");
        // APP1 "Exif" con basura despues de la cabecera: se deja sin rotar y se guarda igual
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(jpeg, 0, 2);
        r.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xE1, 0, 20, 'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0x7F, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0, 0});
        r.write(jpeg, 2, jpeg.length - 2);
        BufferedImage img = leer(guardadoPor(servicio.guardarFoto(subida("image/jpeg", r.toByteArray()), "deportistas")));
        assertEquals(40, img.getWidth());
        assertEquals(20, img.getHeight());
    }

    // ------------------------------------------------------------------ rutas

    @Test
    void guardarYDescargarFuncionanConLaRutaDevuelta() throws Exception {
        String ruta = servicio.guardarFoto(subida("image/jpeg", codificar(rojoYAzul(40, 20), "jpg")), "deportistas");
        assertArrayEquals(guardadoPor(ruta), servicio.descargarFoto(ruta));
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
    void laCarpetaDeDestinoTampocoPuedeSalirDeUploads() throws Exception {
        byte[] jpeg = codificar(rojoYAzul(10, 10), "jpg");
        assertThrows(RuntimeException.class, () -> servicio.guardarFoto(subida("image/jpeg", jpeg), "../fuera"));
    }
}
