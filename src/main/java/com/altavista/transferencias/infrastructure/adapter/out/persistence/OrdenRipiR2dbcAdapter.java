package com.altavista.transferencias.infrastructure.adapter.out.persistence;

import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio;
import com.altavista.transferencias.domain.model.OrdenPendiente;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import static com.altavista.transferencias.infrastructure.adapter.out.persistence.MovimientoR2dbcAdapter.utc;

@Component
class OrdenRipiR2dbcAdapter implements OrdenRipiRepositorio {

    private record Vencida(UUID id, int intentos, OffsetDateTime proximo) {
    }

    private final DatabaseClient db;

    OrdenRipiR2dbcAdapter(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Void> encolar(UUID transferenciaId, Instant ahora) {
        return db.sql("""
                        INSERT INTO orden_ripi (transferencia_id, estado, intentos, proximo_intento)
                        VALUES (:id, 'PENDIENTE', 0, :ahora)""")
                .bind("id", transferenciaId)
                .bind("ahora", utc(ahora))
                .fetch().rowsUpdated()
                .then();
    }

    /** El UPDATE condicionado al valor leído de proximo_intento es el arrendamiento: solo uno lo gana. */
    @Override
    public Flux<OrdenPendiente> reclamarVencidas(Instant ahora, Instant arrendadaHasta, int limite) {
        return db.sql("""
                        SELECT transferencia_id, intentos, proximo_intento FROM orden_ripi
                        WHERE estado = 'PENDIENTE' AND proximo_intento <= :ahora
                        ORDER BY proximo_intento LIMIT :limite""")
                .bind("ahora", utc(ahora))
                .bind("limite", limite)
                .map(r -> new Vencida(r.get("transferencia_id", UUID.class), r.get("intentos", Integer.class),
                        r.get("proximo_intento", OffsetDateTime.class)))
                .all()
                .concatMap(v -> db.sql("""
                                UPDATE orden_ripi SET proximo_intento = :hasta
                                WHERE transferencia_id = :id AND estado = 'PENDIENTE' AND proximo_intento = :anterior""")
                        .bind("hasta", utc(arrendadaHasta))
                        .bind("id", v.id())
                        .bind("anterior", v.proximo())
                        .fetch().rowsUpdated()
                        .filter(filas -> filas > 0)
                        .map(filas -> new OrdenPendiente(v.id(), v.intentos())));
    }

    @Override
    public Mono<Void> reprogramar(UUID transferenciaId, int intentos, Instant proximoIntento) {
        return db.sql("UPDATE orden_ripi SET intentos = :intentos, proximo_intento = :proximo WHERE transferencia_id = :id")
                .bind("intentos", intentos)
                .bind("proximo", utc(proximoIntento))
                .bind("id", transferenciaId)
                .fetch().rowsUpdated()
                .then();
    }

    @Override
    public Mono<Void> cerrar(UUID transferenciaId, Estado estado) {
        return db.sql("UPDATE orden_ripi SET estado = :estado WHERE transferencia_id = :id")
                .bind("estado", estado.name())
                .bind("id", transferenciaId)
                .fetch().rowsUpdated()
                .then();
    }
}
