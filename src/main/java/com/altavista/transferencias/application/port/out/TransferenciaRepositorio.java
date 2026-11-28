package com.altavista.transferencias.application.port.out;

import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.Transferencia;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface TransferenciaRepositorio {

    Mono<Void> guardar(Transferencia transferencia);

    Mono<Void> actualizarEstado(UUID id, EstadoTransferencia estado);

    Mono<Transferencia> buscarPorId(UUID id);

    Mono<Transferencia> buscarPorIdempotencyKey(UUID idempotencyKey);
}
