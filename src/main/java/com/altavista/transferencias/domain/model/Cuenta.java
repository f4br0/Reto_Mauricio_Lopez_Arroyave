package com.altavista.transferencias.domain.model;

public record Cuenta(
        String numero,
        String cliente,
        TipoCuenta tipo,
        EstadoCuenta estado,
        long saldo,
        boolean exentaGmf,
        long debitosGravablesMes) {

    /** La exención solo existe para cuentas de ahorros que el titular marcó como exentas. */
    public boolean aplicaExencionGmf() {
        return exentaGmf && tipo == TipoCuenta.AHORROS;
    }
}
