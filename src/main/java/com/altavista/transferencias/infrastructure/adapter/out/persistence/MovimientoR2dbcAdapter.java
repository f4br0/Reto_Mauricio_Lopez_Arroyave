package com.altavista.transferencias.infrastructure.adapter.out.persistence;

import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.CursorExtracto;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import io.r2dbc.spi.Readable;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Component
class MovimientoR2dbcAdapter implements MovimientoRepositorio {

    private static final String BASE = """
            SELECT id, cuenta, fecha_hora, tipo, concepto, valor, referencia FROM movimiento
            WHERE cuenta = :cuenta AND fecha_hora >= :desde AND fecha_hora < :hasta
            """;
    private static final String ORDEN = " ORDER BY fecha_hora ASC, id ASC LIMIT :limite";
    private static final String DESPUES_DEL_CURSOR =
            " AND (fecha_hora > :cursorFecha OR (fecha_hora = :cursorFecha AND id > :cursorId))";

    private final DatabaseClient db;

    MovimientoR2dbcAdapter(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Void> guardar(Movimiento m) {
        return db.sql("""
                        INSERT INTO movimiento (id, cuenta, fecha_hora, tipo, concepto, valor, referencia)
                        VALUES (NEXT VALUE FOR movimiento_seq, :cuenta, :fecha, :tipo, :concepto, :valor, :referencia)
                        """)
                .bind("cuenta", m.cuenta())
                .bind("fecha", utc(m.fechaHora()))
                .bind("tipo", m.tipo().name())
                .bind("concepto", m.concepto().name())
                .bind("valor", m.valor())
                .bind("referencia", m.referencia())
                .fetch().rowsUpdated()
                .then();
    }

    @Override
    public Mono<List<Movimiento>> extracto(String cuenta, Instant desde, Instant hasta,
                                           CursorExtracto despuesDe, int limite) {
        DatabaseClient.GenericExecuteSpec spec = db
                .sql(BASE + (despuesDe == null ? "" : DESPUES_DEL_CURSOR) + ORDEN)
                .bind("cuenta", cuenta)
                .bind("desde", utc(desde))
                .bind("hasta", utc(hasta))
                .bind("limite", limite);
        if (despuesDe != null) {
            spec = spec.bind("cursorFecha", utc(despuesDe.fechaHora())).bind("cursorId", despuesDe.id());
        }
        return spec.map(MovimientoR2dbcAdapter::aDominio).all().collectList();
    }

    static OffsetDateTime utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }

    private static Movimiento aDominio(Readable r) {
        return new Movimiento(r.get("id", Long.class), r.get("cuenta", String.class),
                r.get("fecha_hora", OffsetDateTime.class).toInstant(),
                TipoMovimiento.valueOf(r.get("tipo", String.class)), Concepto.valueOf(r.get("concepto", String.class)),
                r.get("valor", Long.class), r.get("referencia", String.class));
    }
}
