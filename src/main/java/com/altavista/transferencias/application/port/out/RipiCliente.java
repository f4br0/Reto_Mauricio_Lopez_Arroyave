package com.altavista.transferencias.application.port.out;

import com.altavista.transferencias.domain.model.OrdenRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi;
import reactor.core.publisher.Mono;

public interface RipiCliente {

    /**
     * Envía la orden. Una referencia repetida devuelve el resultado original, así que reenviar es seguro.
     *
     * @throws com.altavista.transferencias.domain.exception.RipiNoDisponibleException mantenimiento o circuito abierto
     * @throws com.altavista.transferencias.domain.exception.RipiFalloException timeout o error inesperado
     */
    Mono<RespuestaRipi> enviar(OrdenRipi orden);
}
