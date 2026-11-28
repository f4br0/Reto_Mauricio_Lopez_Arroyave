package com.altavista.transferencias.domain.service;

public final class Enmascarar {

    private Enmascarar() {
    }

    /** Deja visibles solo los últimos 4 caracteres para logs y mensajes de error. */
    public static String ultimos4(String valor) {
        if (valor == null || valor.isBlank()) {
            return "****";
        }
        String limpio = valor.strip();
        return "****" + limpio.substring(Math.max(0, limpio.length() - 4));
    }
}
