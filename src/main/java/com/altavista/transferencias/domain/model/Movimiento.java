package com.altavista.transferencias.domain.model;

import java.time.Instant;

public record Movimiento(
        Long id,
        String cuenta,
        Instant fechaHora,
        TipoMovimiento tipo,
        Concepto concepto,
        long valor,
        String referencia) {
}
