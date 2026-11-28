package com.altavista.transferencias.domain.exception;

/** RIPI en mantenimiento (503) o circuito abierto: no es un fallo de la orden y no consume reintentos. */
public class RipiNoDisponibleException extends RuntimeException {

    public RipiNoDisponibleException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
