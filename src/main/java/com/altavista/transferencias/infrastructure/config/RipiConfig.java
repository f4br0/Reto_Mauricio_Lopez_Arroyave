package com.altavista.transferencias.infrastructure.config;

import com.altavista.transferencias.application.port.in.DespacharOrdenesUseCase;
import com.altavista.transferencias.application.port.out.CifradorDocumentos;
import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.application.port.out.EjecutorTransaccional;
import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio;
import com.altavista.transferencias.application.port.out.RipiCliente;
import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.application.service.DespachadorOrdenesService;
import com.altavista.transferencias.application.service.DespachadorOrdenesService.Configuracion;
import com.altavista.transferencias.domain.exception.RipiFalloException;
import com.altavista.transferencias.domain.exception.RipiNoDisponibleException;
import com.altavista.transferencias.infrastructure.adapter.out.ripi.RipiWebClientAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Clock;
import java.time.Duration;

@Configuration
class RipiConfig {

    @Bean
    CircuitBreaker circuitBreakerRipi(@Value("${app.ripi.breaker.ventana}") int ventana,
                                      @Value("${app.ripi.breaker.minimo-llamadas}") int minimoLlamadas,
                                      @Value("${app.ripi.breaker.umbral-fallos}") float umbralFallos,
                                      @Value("${app.ripi.breaker.espera-abierto}") Duration esperaAbierto) {
        return CircuitBreaker.of("ripi", CircuitBreakerConfig.custom()
                .slidingWindowSize(ventana)
                .minimumNumberOfCalls(minimoLlamadas)
                .failureRateThreshold(umbralFallos)
                .waitDurationInOpenState(esperaAbierto)
                .permittedNumberOfCallsInHalfOpenState(2)
                .recordExceptions(RipiFalloException.class, RipiNoDisponibleException.class)
                .build());
    }

    @Bean
    RipiCliente ripiCliente(WebClient.Builder builder, CircuitBreaker circuitBreakerRipi,
                            @Value("${app.ripi.base-url}") String baseUrl,
                            @Value("${app.ripi.timeout}") Duration timeout) {
        return new RipiWebClientAdapter(builder.baseUrl(baseUrl).build(), timeout, circuitBreakerRipi);
    }

    @Bean
    DespacharOrdenesUseCase despacharOrdenesUseCase(OrdenRipiRepositorio ordenes, TransferenciaRepositorio transferencias,
                                                    CuentaRepositorio cuentas, MovimientoRepositorio movimientos,
                                                    CifradorDocumentos cifrador, RipiCliente ripi,
                                                    EjecutorTransaccional transaccion, Clock reloj,
                                                    @Value("${app.ripi.despachador.reintentos}") int reintentos,
                                                    @Value("${app.ripi.despachador.backoff-base}") Duration backoffBase,
                                                    @Value("${app.ripi.despachador.espera-no-disponible}") Duration esperaNoDisponible,
                                                    @Value("${app.ripi.despachador.arrendamiento}") Duration arrendamiento,
                                                    @Value("${app.ripi.despachador.lote}") int lote,
                                                    @Value("${app.ripi.despachador.concurrencia}") int concurrencia) {
        return new DespachadorOrdenesService(ordenes, transferencias, cuentas, movimientos, cifrador, ripi,
                transaccion, reloj,
                new Configuracion(reintentos, backoffBase, esperaNoDisponible, arrendamiento, lote, concurrencia));
    }
}
