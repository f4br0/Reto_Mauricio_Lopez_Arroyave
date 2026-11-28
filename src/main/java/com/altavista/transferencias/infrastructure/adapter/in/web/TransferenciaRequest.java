package com.altavista.transferencias.infrastructure.adapter.in.web;

import com.altavista.transferencias.domain.model.TipoDocumento;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record TransferenciaRequest(
        @NotBlank @Pattern(regexp = "^\\d{4}-\\d{4}-\\d{2}$") String cuentaOrigen,
        @NotBlank @Pattern(regexp = "^\\d{4}$") String entidadDestino,
        @NotBlank @Pattern(regexp = "^[0-9A-Za-z-]{4,30}$") String cuentaDestino,
        @NotNull TipoDocumento tipoDocumentoDestino,
        @NotBlank @Pattern(regexp = "^[0-9A-Za-z-]{4,20}$") String documentoDestino,
        @NotNull Long valor) {
}
