package com.varcal.cheermanager.Tenant;

/**
 * Una referencia (nivel, convenio, plan de pago, genero...) no existe o pertenece a otro club.
 *
 * Es una clase propia para que {@code ErrorPublico} reconozca el mensaje como escrito por la aplicacion y el cliente reciba
 * un 400 claro ("Nivel no encontrado con ID: 7"). Con una {@code RuntimeException} generica lanzada desde este paquete, el
 * manejador global la tomaba por un error interno y respondia 500. No se agrega el paquete Tenant a las capas de negocio
 * porque tambien lanza excepciones internas (p. ej. "No hay club en el contexto") que no deben llegar al cliente.
 */
public class ReferenciaInvalidaException extends RuntimeException {

    public ReferenciaInvalidaException(String mensaje) {
        super(mensaje);
    }
}
