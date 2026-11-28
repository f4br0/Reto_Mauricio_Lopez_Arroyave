package com.altavista.transferencias.domain.model;

public record RespuestaRipi(String referencia, Resultado resultado, String motivo) {

    public enum Resultado { ACEPTADA, RECHAZADA }
}
