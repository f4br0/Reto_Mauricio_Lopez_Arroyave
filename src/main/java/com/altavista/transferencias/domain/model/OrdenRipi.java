package com.altavista.transferencias.domain.model;

/** Orden hacia RIPI; el documento viaja en claro solo en este objeto efímero. */
public record OrdenRipi(
        String referencia,
        String entidadOrigen,
        String cuentaOrigen,
        String entidadDestino,
        String cuentaDestino,
        TipoDocumento tipoDocumento,
        String documento,
        long valor) {

    @Override
    public String toString() {
        return "OrdenRipi[referencia=" + referencia + ", valor=" + valor + "]";
    }
}
