package com.altavista.transferencias.application.port.in;

import com.altavista.transferencias.domain.model.TipoDocumento;
import com.altavista.transferencias.domain.model.Transferencia;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface TransferirUseCase {

    Mono<ResultadoTransferencia> transferir(ComandoTransferir comando);

    record ComandoTransferir(
            String cliente,
            UUID idempotencyKey,
            String cuentaOrigen,
            String entidadDestino,
            String cuentaDestino,
            TipoDocumento tipoDocumento,
            String documento,
            long valor) {
    }

    /** {@code repetida} es true cuando la solicitud ya se había procesado con la misma Idempotency-Key. */
    record ResultadoTransferencia(Transferencia transferencia, boolean repetida) {
    }
}
