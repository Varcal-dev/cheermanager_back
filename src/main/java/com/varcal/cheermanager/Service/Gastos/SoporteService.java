package com.varcal.cheermanager.Service.Gastos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.varcal.cheermanager.Models.Gastos.Soporte;
import com.varcal.cheermanager.Service.File.FileStorageService;
import com.varcal.cheermanager.Service.Financiero.FacturaService;
import com.varcal.cheermanager.Tenant.TenantContext;
import com.varcal.cheermanager.repository.Gastos.SoporteRepository;
import com.varcal.cheermanager.repository.Gastos.ObligacionRepository;
import com.varcal.cheermanager.repository.Gastos.TerceroRepository;
import com.varcal.cheermanager.repository.Tesoreria.MovimientoDineroRepository;

/**
 * Soportes en PDF o imagen (F1 1.3). El archivo vive fuera de cualquier ruta publica, bajo clubs/{club}/soportes, con
 * nombre aleatorio. Solo se descarga por el endpoint autenticado del club (filtro de tenant => otro club recibe 404).
 * No se borran: se retiran con motivo y siguen en el historial.
 */
@Service
public class SoporteService {

    public static final long MAXIMO = 5L * 1024 * 1024;
    public static final int MAX_VIGENTES = 10;

    public record Descarga(Soporte soporte, byte[] contenido) {
    }

    private final SoporteRepository soportes;
    private final TerceroRepository terceros;
    private final MovimientoDineroRepository movimientos;
    private final ObligacionRepository obligaciones;
    private final FileStorageService archivos;

    public SoporteService(SoporteRepository soportes, TerceroRepository terceros,
                          MovimientoDineroRepository movimientos, ObligacionRepository obligaciones,
                          FileStorageService archivos) {
        this.obligaciones = obligaciones;
        this.soportes = soportes;
        this.terceros = terceros;
        this.movimientos = movimientos;
        this.archivos = archivos;
    }

    @Transactional(readOnly = true)
    public List<Soporte> listar(String tipo, Integer entidadId) {
        String t = validarTipo(tipo);
        return soportes.findByEntidadTipoAndEntidadIdOrderByIdDesc(t, entidadId);
    }

    @Transactional
    public Soporte subir(String tipo, Integer entidadId, MultipartFile archivo) {
        String t = validarTipo(tipo);
        if (entidadId == null || !existe(t, entidadId)) throw new IllegalArgumentException("El registro al que se adjunta no existe");
        if (archivo == null || archivo.isEmpty()) throw new IllegalArgumentException("El archivo está vacío");
        if (archivo.getSize() > MAXIMO) throw new IllegalArgumentException("El archivo excede el tamaño máximo de 5 MB");
        byte[] contenido;
        try {
            contenido = archivo.getBytes();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer el archivo");
        }
        if (contenido.length > MAXIMO) throw new IllegalArgumentException("El archivo excede el tamaño máximo de 5 MB");
        FileStorageService.Detectado formato = FileStorageService.detectarSoporte(contenido);
        if (formato == null) throw new IllegalArgumentException("Formato no permitido. Solo PDF, JPG, PNG o WebP");
        String hash = sha256(contenido);
        List<Soporte> existentes = soportes.findByEntidadTipoAndEntidadIdOrderByIdDesc(t, entidadId);
        long vigentes = existentes.stream().filter(s -> !Boolean.TRUE.equals(s.getRetirado())).count();
        if (vigentes >= MAX_VIGENTES) throw new IllegalArgumentException("Ya hay " + MAX_VIGENTES + " soportes vigentes; retira alguno antes de subir otro");
        if (existentes.stream().anyMatch(s -> !Boolean.TRUE.equals(s.getRetirado()) && hash.equals(s.getSha256()))) {
            throw new IllegalArgumentException("Ese mismo archivo ya está adjunto");
        }
        String ruta;
        try {
            ruta = archivos.guardarBytes(contenido, "clubs/" + TenantContext.require() + "/soportes", formato.extension());
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo guardar el archivo");
        }
        try {
            Soporte s = new Soporte();
            s.setEntidadTipo(t);
            s.setEntidadId(entidadId);
            s.setNombreOriginal(nombreSeguro(archivo.getOriginalFilename(), formato.extension()));
            s.setTipoMime(formato.mime());
            s.setTamano(contenido.length);
            s.setSha256(hash);
            s.setRuta(ruta);
            s.setSubidoPor(FacturaService.usuarioActualId());
            s.setSubidoEn(LocalDateTime.now());
            s.setRetirado(Boolean.FALSE);
            return soportes.saveAndFlush(s);
        } catch (RuntimeException e) {
            try {
                archivos.eliminarFoto(ruta);
            } catch (IOException ignorado) {
                // el archivo huerfano no expone nada: nadie conoce su ruta
            }
            throw e;
        }
    }

    /** Otro club => EntityNotFoundException (404): el filtro de tenant ya oculta el registro. */
    @Transactional(readOnly = true)
    public Descarga descargar(Integer id) {
        Soporte s = soportes.findById(id).orElseThrow(() -> new EntityNotFoundException("Soporte no encontrado"));
        try {
            byte[] contenido = archivos.descargarFoto(s.getRuta());
            if (!sha256(contenido).equals(s.getSha256())) {
                throw new IllegalStateException("El archivo no coincide con su huella: fue alterado");
            }
            return new Descarga(s, contenido);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer el archivo");
        }
    }

    @Transactional
    public Soporte retirar(Integer id, String motivo) {
        String m = FacturaService.validarMotivo(motivo);
        Soporte s = soportes.findById(id).orElseThrow(() -> new EntityNotFoundException("Soporte no encontrado"));
        if (Boolean.TRUE.equals(s.getRetirado())) throw new IllegalArgumentException("El soporte ya fue retirado");
        s.setRetirado(Boolean.TRUE);
        s.setMotivoRetiro(m);
        s.setRetiradoPor(FacturaService.usuarioActualId());
        s.setRetiradoEn(LocalDateTime.now());
        return soportes.save(s);
    }

    private boolean existe(String tipo, Integer id) {
        if (Soporte.TERCERO.equals(tipo)) return terceros.existsById(id);
        if (Soporte.OBLIGACION.equals(tipo)) return obligaciones.existsById(id);
        return movimientos.existsById(id);
    }

    private static String validarTipo(String tipo) {
        String t = tipo == null ? "" : tipo.trim().toUpperCase();
        if (!Soporte.TERCERO.equals(t) && !Soporte.MOVIMIENTO.equals(t) && !Soporte.OBLIGACION.equals(t)) throw new IllegalArgumentException("Tipo de soporte no válido");
        return t;
    }

    /** Nombre para mostrar: sin rutas ni caracteres de control, acotado; nunca se usa para guardar. */
    static String nombreSeguro(String original, String extension) {
        String n = original == null ? "" : original;
        n = n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1).replaceAll("[\\p{Cntrl}\"<>:|?*]", "").trim();
        if (n.isEmpty()) n = "soporte." + extension;
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
