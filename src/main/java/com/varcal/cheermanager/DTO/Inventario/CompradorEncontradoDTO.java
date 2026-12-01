package com.varcal.cheermanager.DTO.Inventario;

/** A quien pertenece un documento. delClub: es deportista, entrenador o usuario, y la venta quedara como del club. */
public record CompradorEncontradoDTO(boolean encontrado, String nombres, String apellidos, boolean delClub) {
}
