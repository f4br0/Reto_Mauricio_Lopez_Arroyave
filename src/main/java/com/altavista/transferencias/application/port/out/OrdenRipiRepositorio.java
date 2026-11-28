package com.altavista.transferencias.application.port.out;

import com.altavista.transferencias.domain.model.OrdenPendiente;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Cola (outbox) de órdenes hacia RIPI. */
public interface OrdenRipiRepositorio {

    enum Estado { PENDIENTE, ENVIADA, AGOTADA }

    /** Debe ejecutarse en la misma transacción que el débito. */
    Mono<Void> encolar(UUID transferenciaId, Instant ahora);

    /**
     * Reclama hasta {@code limite} órdenes vencidas y las arrienda hasta {@code arrendadaHasta}, de modo que
     * otro ciclo o instancia no las tome mientras se procesan.
     */
    Flux<OrdenPendiente> reclamarVencidas(Instant ahora, Instant arrendadaHasta, int limite);

    Mono<Void> reprogramar(UUID transferenciaId, int intentos, Instant proximoIntento);

    Mono<Void> cerrar(UUID transferenciaId, Estado estado);
}
