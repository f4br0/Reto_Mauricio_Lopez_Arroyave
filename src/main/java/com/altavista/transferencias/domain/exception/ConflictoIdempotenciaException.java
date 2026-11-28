package com.altavista.transferencias.domain.exception;

public class ConflictoIdempotenciaException extends RuntimeException {
    public ConflictoIdempotenciaException(String mensaje) {
        super(mensaje);
    }
}
