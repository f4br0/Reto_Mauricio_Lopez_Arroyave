package com.altavista.transferencias.application.port.out;

import reactor.core.publisher.Mono;

import java.util.function.Supplier;

/** Ejecuta la acción en una única transacción de base de datos, reintentándola ante conflictos de bloqueo. */
public interface EjecutorTransaccional {

    /** El proveedor se invoca de nuevo en cada intento, por lo que debe construir un flujo nuevo. */
    <T> Mono<T> ejecutar(Supplier<Mono<T>> accion);
}
