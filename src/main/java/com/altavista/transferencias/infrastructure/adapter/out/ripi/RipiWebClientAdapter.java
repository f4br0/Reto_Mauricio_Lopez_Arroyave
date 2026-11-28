package com.altavista.transferencias.infrastructure.adapter.out.ripi;

import com.altavista.transferencias.application.port.out.RipiCliente;
import com.altavista.transferencias.domain.exception.RipiFalloException;
import com.altavista.transferencias.domain.exception.RipiNoDisponibleException;
import com.altavista.transferencias.domain.model.OrdenRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi.Resultado;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;

import static com.altavista.transferencias.domain.Constantes.Ripi.PATH_ORDENES;

/** Cliente HTTP de RIPI con timeout por intento y circuit breaker. */
public class RipiWebClientAdapter implements RipiCliente {

    record OrdenDto(String referencia, String entidadOrigen, String cuentaOrigen, String entidadDestino,
                    String cuentaDestino, String tipoDocumento, String documento, long valor) {

        @Override
        public String toString() {
            return "OrdenDto[referencia=" + referencia + "]";
        }
    }

    record RespuestaDto(String referencia, String estado, String motivo) {
    }

    private final WebClient cliente;
    private final Duration timeout;
    private final CircuitBreaker circuitBreaker;

    public RipiWebClientAdapter(WebClient cliente, Duration timeout, CircuitBreaker circuitBreaker) {
        this.cliente = cliente;
        this.timeout = timeout;
        this.circuitBreaker = circuitBreaker;
    }

    @Override
    public Mono<RespuestaRipi> enviar(OrdenRipi o) {
        OrdenDto cuerpo = new OrdenDto(o.referencia(), o.entidadOrigen(), o.cuentaOrigen(), o.entidadDestino(),
                o.cuentaDestino(), o.tipoDocumento().name(), o.documento(), o.valor());
        return cliente.post().uri(PATH_ORDENES)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(cuerpo)
                .exchangeToMono(this::leer)
                .timeout(timeout)
                .onErrorMap(e -> !(e instanceof RipiNoDisponibleException || e instanceof RipiFalloException),
                        e -> new RipiFalloException("RIPI no respondió: " + e.getClass().getSimpleName(), e))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(CallNotPermittedException.class,
                        e -> new RipiNoDisponibleException("Circuito hacia RIPI abierto", e));
    }

    /** 201 trae el resultado nuevo y 409 el original de una referencia ya recibida: ambos son definitivos. */
    private Mono<RespuestaRipi> leer(ClientResponse respuesta) {
        HttpStatus estado = HttpStatus.resolve(respuesta.statusCode().value());
        if (estado == HttpStatus.CREATED || estado == HttpStatus.CONFLICT) {
            return respuesta.bodyToMono(RespuestaDto.class)
                    .map(d -> new RespuestaRipi(d.referencia(), Resultado.valueOf(d.estado()), d.motivo()));
        }
        Mono<Void> descartar = respuesta.releaseBody();
        if (estado == HttpStatus.SERVICE_UNAVAILABLE) {
            return descartar.then(Mono.error(new RipiNoDisponibleException("RIPI en mantenimiento (503)", null)));
        }
        return descartar.then(Mono.error(
                new RipiFalloException("RIPI respondió " + respuesta.statusCode().value(), null)));
    }
}
