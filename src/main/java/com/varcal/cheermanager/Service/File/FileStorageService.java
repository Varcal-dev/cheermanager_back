package com.varcal.cheermanager.Service.File;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Service
public class FileStorageService {

    @Value("${app.documents.upload-dir:./uploads}")
    private String uploadDir;

    private static final String[] TIPOS_PERMITIDOS = {"image/jpeg", "image/png", "image/gif", "image/webp"};
    private static final long TAMAÑO_MAXIMO = 5 * 1024 * 1024; // 5MB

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
            throw new RuntimeException("El archivo no es una imagen valida. Solo se aceptan: JPEG, PNG, GIF, WebP");
        }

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
            throw new RuntimeException("Tipo de archivo no permitido. Solo se aceptan: JPEG, PNG, GIF, WebP");
        }

        // Validar tamaño
        if (file.getSize() > TAMAÑO_MAXIMO) {
            throw new RuntimeException("El archivo excede el tamaño máximo de 5MB");
        }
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
