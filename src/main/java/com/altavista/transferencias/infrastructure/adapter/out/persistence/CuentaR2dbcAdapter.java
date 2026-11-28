package com.altavista.transferencias.infrastructure.adapter.out.persistence;

import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.domain.model.Cuenta;
import com.altavista.transferencias.domain.model.EstadoCuenta;
import com.altavista.transferencias.domain.model.TipoCuenta;
import io.r2dbc.spi.Readable;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
class CuentaR2dbcAdapter implements CuentaRepositorio {

    private static final String COLUMNAS =
            "SELECT numero, cliente, tipo, estado, saldo, exenta_gmf, debitos_gravables_mes FROM cuenta WHERE numero = :numero";

    private final DatabaseClient db;

    CuentaR2dbcAdapter(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Cuenta> buscar(String numero) {
        return leer(COLUMNAS, numero);
    }

    /** FOR UPDATE: la fila queda bloqueada hasta que termine la transacción reactiva en curso. */
    @Override
    public Mono<Cuenta> buscarBloqueando(String numero) {
        return leer(COLUMNAS + " FOR UPDATE", numero);
    }

    @Override
    public Mono<Void> actualizarOrigen(String numero, long nuevoSaldo, long nuevosDebitosGravablesMes) {
        return db.sql("UPDATE cuenta SET saldo = :saldo, debitos_gravables_mes = :acumulado WHERE numero = :numero")
                .bind("saldo", nuevoSaldo)
                .bind("acumulado", nuevosDebitosGravablesMes)
                .bind("numero", numero)
                .fetch().rowsUpdated()
                .then();
    }

    @Override
    public Mono<Boolean> acreditar(String numero, long valor) {
        return db.sql("UPDATE cuenta SET saldo = saldo + :valor WHERE numero = :numero AND estado <> 'CERRADA'")
                .bind("valor", valor)
                .bind("numero", numero)
                .fetch().rowsUpdated()
                .map(filas -> filas > 0);
    }

    private Mono<Cuenta> leer(String sql, String numero) {
        return db.sql(sql).bind("numero", numero).map(CuentaR2dbcAdapter::aDominio).one();
    }

    private static Cuenta aDominio(Readable r) {
        return new Cuenta(r.get("numero", String.class), r.get("cliente", String.class),
                TipoCuenta.valueOf(r.get("tipo", String.class)), EstadoCuenta.valueOf(r.get("estado", String.class)),
                r.get("saldo", Long.class), r.get("exenta_gmf", Boolean.class),
                r.get("debitos_gravables_mes", Long.class));
    }
}
