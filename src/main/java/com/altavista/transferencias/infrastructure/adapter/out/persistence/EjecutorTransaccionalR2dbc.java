package com.altavista.transferencias.infrastructure.adapter.out.persistence;

import com.altavista.transferencias.application.port.out.EjecutorTransaccional;
import com.altavista.transferencias.domain.Constantes.Reintentos;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.util.function.Supplier;

@Component
class EjecutorTransaccionalR2dbc implements EjecutorTransaccional {

    private final TransactionalOperator operador;

    EjecutorTransaccionalR2dbc(ReactiveTransactionManager manager) {
        this.operador = TransactionalOperator.create(manager);
    }

    /**
     * Reintenta ante deadlock o timeout de bloqueo (p. ej. dos transferencias cruzadas A→B y B→A) y ante
     * violación de la Idempotency-Key única por una carrera: en el reintento la solicitud previa ya existe.
     */
    @Override
    public <T> Mono<T> ejecutar(Supplier<Mono<T>> accion) {
        return Mono.defer(() -> operador.transactional(accion.get()))
                .retryWhen(                Retry.backoff(Reintentos.MAXIMO, Reintentos.ESPERA_INICIAL)
                                        .maxBackoff(Reintentos.ESPERA_MAXIMA)
                        .filter(e -> e instanceof TransientDataAccessException
                                || e instanceof DataIntegrityViolationException)
                        .onRetryExhaustedThrow((spec, agotado) -> agotado.failure()));
    }
}
