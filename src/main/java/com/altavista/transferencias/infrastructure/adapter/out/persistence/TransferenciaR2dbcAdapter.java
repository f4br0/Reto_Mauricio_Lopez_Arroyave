package com.altavista.transferencias.infrastructure.adapter.out.persistence;

import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.domain.model.CodigoRechazo;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.TipoDocumento;
import com.altavista.transferencias.domain.model.Transferencia;
import io.r2dbc.spi.Readable;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Component
class TransferenciaR2dbcAdapter implements TransferenciaRepositorio {

    private static final String SELECT = """
            SELECT id, referencia, idempotency_key, cliente, cuenta_origen, entidad_destino, cuenta_destino,
                   tipo_documento, documento_cifrado, valor, gmf, debito_total, estado, codigo_rechazo, fecha_hora
            FROM transferencia WHERE\s""";

    private final DatabaseClient db;

    TransferenciaR2dbcAdapter(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Void> guardar(Transferencia t) {
        DatabaseClient.GenericExecuteSpec spec = db.sql("""
                        INSERT INTO transferencia (id, referencia, idempotency_key, cliente, cuenta_origen,
                            entidad_destino, cuenta_destino, tipo_documento, documento_cifrado, valor, gmf,
                            debito_total, estado, codigo_rechazo, fecha_hora)
                        VALUES (:id, :referencia, :key, :cliente, :origen, :entidad, :destino, :tipoDoc, :doc,
                            :valor, :gmf, :debito, :estado, :codigo, :fecha)
                        """)
                .bind("id", t.id())
                .bind("referencia", t.referencia())
                .bind("key", t.idempotencyKey())
                .bind("cliente", t.cliente())
                .bind("origen", t.cuentaOrigen())
                .bind("entidad", t.entidadDestino())
                .bind("destino", t.cuentaDestino())
                .bind("tipoDoc", t.tipoDocumento().name())
                .bind("doc", t.documentoCifrado())
                .bind("valor", t.valor())
                .bind("gmf", t.gmf())
                .bind("debito", t.debitoTotal())
                .bind("estado", t.estado().name())
                .bind("fecha", MovimientoR2dbcAdapter.utc(t.fechaHora()));
        spec = t.codigoRechazo() == null
                ? spec.bindNull("codigo", String.class)
                : spec.bind("codigo", t.codigoRechazo().name());
        return spec.fetch().rowsUpdated().then();
    }

    @Override
    public Mono<Void> actualizarEstado(UUID id, EstadoTransferencia estado) {
        return db.sql("UPDATE transferencia SET estado = :estado WHERE id = :id")
                .bind("estado", estado.name())
                .bind("id", id)
                .fetch().rowsUpdated()
                .then();
    }

    @Override
    public Mono<Transferencia> buscarPorId(UUID id) {
        return db.sql(SELECT + "id = :id").bind("id", id).map(TransferenciaR2dbcAdapter::aDominio).one();
    }

    @Override
    public Mono<Transferencia> buscarPorIdempotencyKey(UUID key) {
        return db.sql(SELECT + "idempotency_key = :key").bind("key", key)
                .map(TransferenciaR2dbcAdapter::aDominio).one();
    }

    private static Transferencia aDominio(Readable r) {
        String codigo = r.get("codigo_rechazo", String.class);
        return new Transferencia(r.get("id", UUID.class), r.get("referencia", String.class),
                r.get("idempotency_key", UUID.class), r.get("cliente", String.class),
                r.get("cuenta_origen", String.class), r.get("entidad_destino", String.class),
                r.get("cuenta_destino", String.class), TipoDocumento.valueOf(r.get("tipo_documento", String.class)),
                r.get("documento_cifrado", String.class), r.get("valor", Long.class), r.get("gmf", Long.class),
                r.get("debito_total", Long.class), EstadoTransferencia.valueOf(r.get("estado", String.class)),
                codigo == null ? null : CodigoRechazo.valueOf(codigo),
                r.get("fecha_hora", OffsetDateTime.class).toInstant());
    }
}
