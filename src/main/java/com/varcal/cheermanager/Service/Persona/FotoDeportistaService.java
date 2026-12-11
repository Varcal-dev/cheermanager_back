package com.varcal.cheermanager.Service.Persona;

import com.varcal.cheermanager.DTO.Persona.UploadFotoDTO;
import com.varcal.cheermanager.Models.Personas.Deportista;
import com.varcal.cheermanager.Service.File.FileStorageService;
import com.varcal.cheermanager.config.ErrorPublico;
import com.varcal.cheermanager.repository.Personas.DeportistaRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** Foto de perfil del deportista: guardar, descargar y eliminar. (Antes vivia en PersonaService.) */
@Service
public class FotoDeportistaService {

    @Autowired
    private DeportistaRepository deportistaRepository;

    @Autowired
    private FileStorageService fileStorageService;

    // Método para guardar foto de perfil del deportista
    public UploadFotoDTO guardarFotoDeportista(Integer deportistaId, MultipartFile archivo) {
        try {
            Deportista deportista = deportistaRepository.findById(deportistaId)
                    .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

            String fotoAnterior = deportista.getFotoPerfil();

            // Guardar primero la nueva foto: si falla la validacion o el guardado, la foto anterior sigue intacta
            String rutaFoto = fileStorageService.guardarFoto(archivo, "deportistas");

            // Actualizar deportista con la ruta de la foto
            try {
                deportista.setFotoPerfil(rutaFoto);
                deportistaRepository.save(deportista);
            } catch (RuntimeException e) {
                // No quedo registrada: se descarta el archivo nuevo para no dejarlo huerfano
                try {
                    fileStorageService.eliminarFoto(rutaFoto);
                } catch (Exception ignorado) {
                    // el error original es el que importa
                }
                throw e;
            }

            // Solo cuando la nueva ya esta registrada se elimina la anterior
            if (fotoAnterior != null && !fotoAnterior.isEmpty()) {
                try {
                    fileStorageService.eliminarFoto(fotoAnterior);
                } catch (Exception e) {
                    // Log del error pero continuar: preferible un archivo huerfano a perder la foto vigente
                }
            }

            return new UploadFotoDTO(
                    true,
                    "Foto guardada exitosamente",
                    archivo.getOriginalFilename(),
                    "/api/deportistas/" + deportistaId + "/foto");
        } catch (Exception e) {
            return new UploadFotoDTO(
                    false,
                    "Error al guardar la foto: " + ErrorPublico.de(e),
                    null,
                    null);
        }
    }

    // Método para obtener la foto del deportista
    public byte[] obtenerFotoDeportista(Integer deportistaId) throws Exception {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        if (deportista.getFotoPerfil() == null || deportista.getFotoPerfil().isEmpty()) {
            throw new RuntimeException("El deportista no tiene foto de perfil");
        }

        return fileStorageService.descargarFoto(deportista.getFotoPerfil());
    }

    // Método para eliminar foto del deportista
    public void eliminarFotoDeportista(Integer deportistaId) throws Exception {
        Deportista deportista = deportistaRepository.findById(deportistaId)
                .orElseThrow(() -> new RuntimeException("Deportista no encontrado con ID: " + deportistaId));

        if (deportista.getFotoPerfil() != null && !deportista.getFotoPerfil().isEmpty()) {
            fileStorageService.eliminarFoto(deportista.getFotoPerfil());
            deportista.setFotoPerfil(null);
            deportistaRepository.save(deportista);
        }
    }
}
