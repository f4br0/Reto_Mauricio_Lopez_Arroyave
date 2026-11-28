package com.altavista.transferencias.application.port.in;

import com.altavista.transferencias.domain.model.Transferencia;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface ConsultarTransferenciaUseCase {

    Mono<Transferencia> consultar(String cliente, UUID id);
}
