package com.altavista.transferencias.domain.model;

import java.time.Instant;

/** Posición del último movimiento entregado; permite paginar por keyset sobre (fecha_hora, id). */
public record CursorExtracto(Instant fechaHora, long id) {
}
