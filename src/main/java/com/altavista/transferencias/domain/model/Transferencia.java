package com.altavista.transferencias.domain.model;

import java.time.Instant;
import java.util.UUID;

public record Transferencia(
        UUID id,
        String referencia,
        UUID idempotencyKey,
        String cliente,
        String cuentaOrigen,
        String entidadDestino,
        String cuentaDestino,
        TipoDocumento tipoDocumento,
        String documentoCifrado,
        long valor,
        long gmf,
        long debitoTotal,
        EstadoTransferencia estado,
        CodigoRechazo codigoRechazo,
        Instant fechaHora) {
}
