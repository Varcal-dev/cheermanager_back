package com.varcal.cheermanager.Service.File;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.awt.geom.AffineTransform;
import java.awt.image.AffineTransformOp;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Iterator;
import java.util.UUID;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

@Service
public class FileStorageService {

    @Value("${app.documents.upload-dir:./uploads}")
    private String uploadDir;

    // Foto de perfil: solo JPEG y PNG (S-3b). GIF y WebP ya no se aceptan: el JDK no puede recodificarlos para limpiarles
    // los metadatos. Los comprobantes contables (detectarSoporte) siguen aceptando WebP: son otro modulo.
    private static final String[] TIPOS_PERMITIDOS = {"image/jpeg", "image/png"};
    private static final long TAMAÑO_MAXIMO = 5 * 1024 * 1024; // 5MB
    /** Tope de pixeles de una foto (un PNG de pocos KB puede declarar dimensiones enormes y agotar la memoria al decodificarlo). */
    private static final long MAX_PIXELES = 25_000_000L;
    private static final float CALIDAD_JPEG = 0.9f;

    /** Formatos de imagen aceptados, reconocidos por los primeros bytes del archivo (no por lo que declare el cliente). */
    private enum Formato {
        JPEG("jpg"), PNG("png"), GIF("gif"), WEBP("webp");

        final String extension;

        Formato(String extension) {
            this.extension = extension;
        }
    }

    public String guardarFoto(MultipartFile file, String carpeta) throws IOException {
        validarArchivo(file);
        byte[] contenido = file.getBytes();
        // S-3: el formato real sale de los bytes; el nombre y el Content-Type que envia el cliente no mandan.
        Formato formato = detectarFormato(contenido);
        if (formato == null) {
            throw new RuntimeException("El archivo no es una imagen valida. Solo se aceptan: JPEG o PNG");
        }
        if (formato != Formato.JPEG && formato != Formato.PNG) {
            throw new RuntimeException("Las fotos deben ser JPEG o PNG (GIF y WebP ya no se aceptan)");
        }
        // S-3b: la imagen se decodifica y se vuelve a codificar. Asi se descartan los metadatos (EXIF: ubicacion GPS, modelo
        // del telefono, fecha...; sobre todo en fotos de menores) y se garantiza que lo guardado es solo una imagen valida.
        contenido = recodificar(contenido, formato);

        // Crear directorio si no existe (siempre dentro de uploads)
        Path dirPath = resolverDentroDeUploads(carpeta);
        Files.createDirectories(dirPath);

        // Generar nombre unico; la extension la fija el formato detectado
        String nombreArchivo = UUID.randomUUID().toString() + "." + formato.extension;

        // Guardar archivo
        Path filePath = dirPath.resolve(nombreArchivo);
        Files.write(filePath, contenido);

        return carpeta + "/" + nombreArchivo;
    }

    /** Formatos de soporte contable aceptados (PDF e imagenes), por firma de bytes. */
    public record Detectado(String extension, String mime) {
    }

    /**
     * Guarda bytes ya validados por el llamador bajo uploads/{carpeta}/{uuid}.{extension}. El nombre lo genera el
     * servidor (nunca el cliente) y la ruta se confina a uploads.
     */
    public String guardarBytes(byte[] contenido, String carpeta, String extension) throws IOException {
        if (contenido == null || contenido.length == 0) throw new RuntimeException("El archivo está vacío");
        if (extension == null || !extension.matches("[a-z0-9]{2,5}")) throw new RuntimeException("Extensión no válida");
        Path dirPath = resolverDentroDeUploads(carpeta);
        Files.createDirectories(dirPath);
        String nombre = UUID.randomUUID() + "." + extension;
        Files.write(dirPath.resolve(nombre), contenido);
        return carpeta + "/" + nombre;
    }

    /** Reconoce PDF, JPEG, PNG o WebP por los primeros bytes. null si es otra cosa (ejecutables, HTML, GIF, etc.). */
    public static Detectado detectarSoporte(byte[] b) {
        if (b == null) return null;
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') {
            return new Detectado("pdf", "application/pdf");
        }
        Formato f = detectarFormato(b);
        if (f == Formato.JPEG) return new Detectado("jpg", "image/jpeg");
        if (f == Formato.PNG) return new Detectado("png", "image/png");
        if (f == Formato.WEBP) return new Detectado("webp", "image/webp");
        return null;
    }

    public void eliminarFoto(String rutaArchivo) throws IOException {
        if (rutaArchivo == null || rutaArchivo.isEmpty()) {
            return;
        }

        Path filePath = resolverDentroDeUploads(rutaArchivo);
        if (Files.exists(filePath)) {
            Files.delete(filePath);
        }
    }

    public byte[] descargarFoto(String rutaArchivo) throws IOException {
        if (rutaArchivo == null || rutaArchivo.isEmpty()) {
            throw new RuntimeException("Ruta de archivo inválida");
        }

        Path filePath = resolverDentroDeUploads(rutaArchivo);
        if (!Files.exists(filePath)) {
            throw new RuntimeException("Archivo no encontrado: " + rutaArchivo);
        }

        return Files.readAllBytes(filePath);
    }

    /**
     * Defensa en profundidad: la ruta se normaliza y debe quedar dentro del directorio de uploads. Hoy las rutas salen
     * solo de la base de datos (las genera guardarFoto), pero asi un valor corrupto o manipulado ("../", ruta absoluta)
     * nunca puede leer ni borrar fuera de uploads.
     */
    private Path resolverDentroDeUploads(String ruta) {
        Path base = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path destino = base.resolve(ruta).normalize();
        if (!destino.startsWith(base) || destino.equals(base)) {
            throw new RuntimeException("Ruta de archivo inválida");
        }
        return destino;
    }

    private void validarArchivo(MultipartFile file) {
        if (file.isEmpty()) {
            throw new RuntimeException("El archivo está vacío");
        }

        // Validar tipo MIME declarado (primer filtro; el contenido real se valida despues en detectarFormato)
        boolean tipoValido = false;
        for (String tipo : TIPOS_PERMITIDOS) {
            if (file.getContentType() != null && file.getContentType().equals(tipo)) {
                tipoValido = true;
                break;
            }
        }
        if (!tipoValido) {
            throw new RuntimeException("Tipo de archivo no permitido. Solo se aceptan: JPEG o PNG");
        }

        // Validar tamaño
        if (file.getSize() > TAMAÑO_MAXIMO) {
            throw new RuntimeException("El archivo excede el tamaño máximo de 5MB");
        }
    }

    /**
     * Decodifica la imagen y la vuelve a escribir sin metadatos. En un JPEG aplica antes la orientacion EXIF: los telefonos
     * guardan la foto "acostada" y marcan la rotacion en el EXIF; si solo se borrara el EXIF, las fotos verticales quedarian
     * de lado. El resultado se convierte a sRGB (getRGB), asi el color no depende de un perfil que ya no se conserva.
     */
    private static byte[] recodificar(byte[] original, Formato formato) throws IOException {
        boolean jpeg = formato == Formato.JPEG;
        String nombre = jpeg ? "jpeg" : "png";
        BufferedImage imagen = leerImagen(original, nombre);
        if (jpeg) {
            imagen = aplicarOrientacion(comoRgbOGris(imagen), orientacionExif(original));
        } else if (imagen.getType() == BufferedImage.TYPE_CUSTOM) {
            imagen = copiar(imagen, imagen.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        }
        return escribirImagen(imagen, nombre);
    }

    private static BufferedImage leerImagen(byte[] original, String nombreFormato) throws IOException {
        Iterator<ImageReader> lectores = ImageIO.getImageReadersByFormatName(nombreFormato);
        if (!lectores.hasNext()) {
            throw new IOException("No hay lector de imagenes " + nombreFormato);
        }
        ImageReader lector = lectores.next();
        try (ImageInputStream entrada = new MemoryCacheImageInputStream(new ByteArrayInputStream(original))) {
            lector.setInput(entrada, true, true);
            // Un JPEG cortado NO lanza error: el lector emite una advertencia ("Premature end of JPEG file") y rellena el
            // resto de la imagen. Se detecta para no guardar una foto a medias.
            boolean[] incompleta = {false};
            lector.addIIOReadWarningListener((origen, aviso) -> {
                if (aviso != null && aviso.toLowerCase(java.util.Locale.ROOT).contains("premature")) {
                    incompleta[0] = true;
                }
            });
            // Las dimensiones se leen de la cabecera, ANTES de decodificar los pixeles.
            long ancho = lector.getWidth(0);
            long alto = lector.getHeight(0);
            if (ancho <= 0 || alto <= 0 || ancho * alto > MAX_PIXELES) {
                throw new RuntimeException("La imagen es demasiado grande (maximo " + (MAX_PIXELES / 1_000_000) + " megapixeles)");
            }
            BufferedImage imagen = lector.read(0);
            if (incompleta[0]) {
                throw new RuntimeException("La imagen esta incompleta o danada: vuelva a tomarla o a exportarla");
            }
            return imagen;
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException | NegativeArraySizeException e) {
            throw new RuntimeException("No se pudo leer la imagen: use un JPEG o PNG estandar (en colores RGB o escala de grises)");
        } finally {
            lector.dispose();
        }
    }

    private static byte[] escribirImagen(BufferedImage imagen, String nombreFormato) throws IOException {
        Iterator<ImageWriter> escritores = ImageIO.getImageWritersByFormatName(nombreFormato);
        if (!escritores.hasNext()) {
            throw new IOException("No hay escritor de imagenes " + nombreFormato);
        }
        ImageWriter escritor = escritores.next();
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ImageOutputStream flujo = new MemoryCacheImageOutputStream(salida)) {
            escritor.setOutput(flujo);
            ImageWriteParam parametros = escritor.getDefaultWriteParam();
            if ("jpeg".equals(nombreFormato)) {
                parametros.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                parametros.setCompressionQuality(CALIDAD_JPEG);
            }
            // Sin metadatos (null): solo la imagen. No se copia nada del archivo original.
            escritor.write(null, new IIOImage(imagen, null, null), parametros);
        } finally {
            escritor.dispose();
        }
        return salida.toByteArray();
    }

    /** Deja la imagen en un tipo estandar que el escritor JPEG acepta (RGB o gris). */
    private static BufferedImage comoRgbOGris(BufferedImage imagen) {
        int t = imagen.getType();
        if (t == BufferedImage.TYPE_3BYTE_BGR || t == BufferedImage.TYPE_INT_RGB || t == BufferedImage.TYPE_BYTE_GRAY) {
            return imagen;
        }
        return copiar(imagen, BufferedImage.TYPE_INT_RGB);
    }

    /** Copia fila a fila (sin Graphics2D, que no hace falta ni fuentes): getRGB convierte cualquier espacio de color a sRGB. */
    private static BufferedImage copiar(BufferedImage origen, int tipo) {
        int ancho = origen.getWidth();
        int alto = origen.getHeight();
        BufferedImage copia = new BufferedImage(ancho, alto, tipo);
        int[] fila = new int[ancho];
        for (int y = 0; y < alto; y++) {
            origen.getRGB(0, y, ancho, 1, fila, 0, ancho);
            copia.setRGB(0, y, ancho, 1, fila, 0, ancho);
        }
        return copia;
    }

    /** Orientacion EXIF (1 a 8) de un JPEG; 1 (sin rotar) si no la trae o el EXIF esta mal formado. */
    static int orientacionExif(byte[] b) {
        try {
            int i = 2; // despues de SOI (FF D8)
            while (i + 4 <= b.length) {
                if ((b[i] & 0xFF) != 0xFF) {
                    break;
                }
                int marcador = b[i + 1] & 0xFF;
                if (marcador == 0xFF) {
                    i++; // relleno
                    continue;
                }
                if (marcador == 0xDA || marcador == 0xD9) {
                    break; // empiezan los datos de imagen / fin: ya no hay mas EXIF
                }
                int largo = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                if (largo < 2) {
                    break;
                }
                if (marcador == 0xE1 && largo >= 16 && b[i + 4] == 'E' && b[i + 5] == 'x' && b[i + 6] == 'i'
                        && b[i + 7] == 'f' && b[i + 8] == 0 && b[i + 9] == 0) {
                    int tiff = i + 10;
                    boolean little = b[tiff] == 'I' && b[tiff + 1] == 'I';
                    if (!little && !(b[tiff] == 'M' && b[tiff + 1] == 'M')) {
                        return 1;
                    }
                    if (leer16(b, tiff + 2, little) != 42) {
                        return 1;
                    }
                    int ifd = tiff + (int) leer32(b, tiff + 4, little);
                    int entradas = leer16(b, ifd, little);
                    for (int e = 0; e < entradas; e++) {
                        int p = ifd + 2 + e * 12;
                        if (leer16(b, p, little) == 0x0112) { // Orientation
                            int valor = leer16(b, p + 8, little);
                            return valor >= 1 && valor <= 8 ? valor : 1;
                        }
                    }
                    return 1;
                }
                i += 2 + largo;
            }
        } catch (RuntimeException exifMalFormado) {
            // un EXIF ilegible no debe impedir guardar la foto: se deja sin rotar
        }
        return 1;
    }

    private static int leer16(byte[] b, int pos, boolean little) {
        return little ? ((b[pos + 1] & 0xFF) << 8) | (b[pos] & 0xFF) : ((b[pos] & 0xFF) << 8) | (b[pos + 1] & 0xFF);
    }

    private static long leer32(byte[] b, int pos, boolean little) {
        return little
                ? ((long) (b[pos + 3] & 0xFF) << 24) | ((b[pos + 2] & 0xFF) << 16) | ((b[pos + 1] & 0xFF) << 8) | (b[pos] & 0xFF)
                : ((long) (b[pos] & 0xFF) << 24) | ((b[pos + 1] & 0xFF) << 16) | ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
    }

    /** Aplica a los pixeles la rotacion/volteo que indica la orientacion EXIF, para mostrar la foto derecha sin el EXIF. */
    private static BufferedImage aplicarOrientacion(BufferedImage img, int orientacion) {
        if (orientacion <= 1 || orientacion > 8) {
            return img;
        }
        double w = img.getWidth();
        double h = img.getHeight();
        AffineTransform t = switch (orientacion) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);   // espejo horizontal
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);  // 180 grados
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);   // espejo vertical
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);    // transpuesta
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);   // 90 grados a la derecha
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);  // transversa
            default -> new AffineTransform(0, -1, 1, 0, 0, w);  // 8: 90 grados a la izquierda
        };
        return new AffineTransformOp(t, AffineTransformOp.TYPE_NEAREST_NEIGHBOR).filter(img, null);
    }

    /** Reconoce el formato por los bytes iniciales (firma del archivo). null si no es un formato permitido. */
    private static Formato detectarFormato(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return Formato.JPEG;
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return Formato.PNG;
        }
        if (b.length >= 6) {
            String cabecera = new String(b, 0, 6, StandardCharsets.ISO_8859_1);
            if (cabecera.equals("GIF87a") || cabecera.equals("GIF89a")) {
                return Formato.GIF;
            }
        }
        if (b.length >= 12 && new String(b, 0, 4, StandardCharsets.ISO_8859_1).equals("RIFF")
                && new String(b, 8, 4, StandardCharsets.ISO_8859_1).equals("WEBP")) {
            return Formato.WEBP;
        }
        return null;
    }
}
