package com.altavista.transferencias.application.port.out;

import com.altavista.transferencias.domain.model.CursorExtracto;
import com.altavista.transferencias.domain.model.Movimiento;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

public interface MovimientoRepositorio {

    Mono<Void> guardar(Movimiento movimiento);

    /**
     * Movimientos de la cuenta con fecha en [desde, hasta), ordenados por (fecha_hora, id),
     * posteriores al cursor si se indica. Emite como máximo {@code limite} filas.
     */
    Mono<List<Movimiento>> extracto(String cuenta, Instant desde, Instant hasta, CursorExtracto despuesDe, int limite);
}
