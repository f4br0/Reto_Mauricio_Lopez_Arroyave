package com.altavista.transferencias.infrastructure.adapter.in.scheduler;

import com.altavista.transferencias.application.port.in.DespacharOrdenesUseCase;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;

/** Dispara el despacho de órdenes a RIPI de forma periódica, sin solapar ciclos. */
@Component
@ConditionalOnProperty(name = "app.ripi.despachador.habilitado", havingValue = "true", matchIfMissing = true)
class DespachadorProgramado {

    private static final Logger LOG = LoggerFactory.getLogger(DespachadorProgramado.class);

    private final DespacharOrdenesUseCase despachador;
    private final Duration intervalo;
    private Disposable suscripcion;

    DespachadorProgramado(DespacharOrdenesUseCase despachador,
                          @Value("${app.ripi.despachador.intervalo}") Duration intervalo) {
        this.despachador = despachador;
        this.intervalo = intervalo;
    }

    @EventListener(ApplicationReadyEvent.class)
    void iniciar() {
        suscripcion = Flux.interval(intervalo)
                .onBackpressureDrop()
                .concatMap(tick -> despachador.despachar()
                        .onErrorResume(e -> {
                            LOG.error("Ciclo de despacho fallido: {}", e.getClass().getSimpleName());
                            return Mono.empty();
                        }))
                .subscribe();
    }

    @PreDestroy
    void detener() {
        if (suscripcion != null) {
            suscripcion.dispose();
        }
    }
}
