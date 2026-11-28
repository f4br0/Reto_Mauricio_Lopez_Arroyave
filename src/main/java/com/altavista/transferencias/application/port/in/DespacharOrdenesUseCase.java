package com.altavista.transferencias.application.port.in;

import reactor.core.publisher.Mono;

public interface DespacharOrdenesUseCase {

    /** Procesa las órdenes vencidas de la cola y emite cuántas atendió. */
    Mono<Long> despachar();
}
