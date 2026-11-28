package com.altavista.transferencias.domain.model;

import java.util.UUID;

/** Entrada reclamada de la cola de envío; {@code intentos} cuenta solo los fallos que consumen reintentos. */
public record OrdenPendiente(UUID transferenciaId, int intentos) {
}
