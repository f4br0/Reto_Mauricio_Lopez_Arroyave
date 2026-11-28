package com.altavista.transferencias.domain.exception;

/** Timeout, error de red o respuesta inesperada de RIPI: el resultado de la orden es desconocido. */
public class RipiFalloException extends RuntimeException {

    public RipiFalloException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
