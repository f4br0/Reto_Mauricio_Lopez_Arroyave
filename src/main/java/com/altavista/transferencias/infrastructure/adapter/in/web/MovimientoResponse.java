package com.altavista.transferencias.infrastructure.adapter.in.web;

import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.model.TipoMovimiento;

import static com.altavista.transferencias.domain.Constantes.Tiempo.COLOMBIA;
import static com.altavista.transferencias.domain.Constantes.Tiempo.FORMATO_FECHA_HORA;

public record MovimientoResponse(
        long id,
        String fechaHora,
        TipoMovimiento tipo,
        Concepto concepto,
        long valor,
        String referencia) {

    static MovimientoResponse de(Movimiento m) {
        // Siempre con milisegundos y offset de Colombia, para trazabilidad y orden estable.
        return new MovimientoResponse(m.id(), FORMATO_FECHA_HORA.format(m.fechaHora().atZone(COLOMBIA)),
                m.tipo(), m.concepto(), m.valor(), m.referencia());
    }
}
