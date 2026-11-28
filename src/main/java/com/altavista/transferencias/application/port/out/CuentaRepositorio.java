package com.altavista.transferencias.application.port.out;

import com.altavista.transferencias.domain.model.Cuenta;
import reactor.core.publisher.Mono;

public interface CuentaRepositorio {

    /** Vacío si la cuenta no existe. */
    Mono<Cuenta> buscar(String numero);

    /** Lee la cuenta bloqueándola hasta el fin de la transacción en curso. */
    Mono<Cuenta> buscarBloqueando(String numero);

    Mono<Void> actualizarOrigen(String numero, long nuevoSaldo, long nuevosDebitosGravablesMes);

    /** Suma al saldo en una sola sentencia atómica. Emite false si la cuenta no existe o está CERRADA. */
    Mono<Boolean> acreditar(String numero, long valor);
}
