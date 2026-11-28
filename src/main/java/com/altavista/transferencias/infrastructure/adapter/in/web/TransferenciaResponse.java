package com.altavista.transferencias.infrastructure.adapter.in.web;

import com.altavista.transferencias.domain.model.CodigoRechazo;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.Transferencia;

import java.util.UUID;

/** No expone cuentas, documentos ni el cliente: solo el resultado de la transferencia. */
public record TransferenciaResponse(
        UUID id,
        EstadoTransferencia estado,
        long valor,
        long gmf,
        long debitoTotal,
        CodigoRechazo codigoRechazo) {

    static TransferenciaResponse de(Transferencia t) {
        return new TransferenciaResponse(t.id(), t.estado(), t.valor(), t.gmf(), t.debitoTotal(), t.codigoRechazo());
    }
}
