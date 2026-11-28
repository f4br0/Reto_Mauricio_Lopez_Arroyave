package com.altavista.transferencias.application.port.in;

import com.altavista.transferencias.domain.model.Movimiento;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;

public interface ConsultarExtractoUseCase {

    Mono<PaginaMovimientos> consultar(ConsultaExtracto consulta);

    /** {@code limite} y {@code cursor} son opcionales. Las fechas se interpretan en hora de Colombia, ambas inclusivas. */
    record ConsultaExtracto(String cliente, String cuenta, LocalDate desde, LocalDate hasta, Integer limite, String cursor) {
    }

    record PaginaMovimientos(List<Movimiento> movimientos, String siguienteCursor) {
    }
}
