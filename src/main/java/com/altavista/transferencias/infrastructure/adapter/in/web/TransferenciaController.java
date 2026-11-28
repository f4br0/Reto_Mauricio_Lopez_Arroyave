package com.altavista.transferencias.infrastructure.adapter.in.web;

import com.altavista.transferencias.application.port.in.ConsultarTransferenciaUseCase;
import com.altavista.transferencias.application.port.in.TransferirUseCase;
import com.altavista.transferencias.application.port.in.TransferirUseCase.ComandoTransferir;
import com.altavista.transferencias.application.port.in.TransferirUseCase.ResultadoTransferencia;
import com.altavista.transferencias.domain.exception.SolicitudInvalidaException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

import static com.altavista.transferencias.domain.Constantes.Web.HEADER_REPETIDA;

@RestController
class TransferenciaController {


    private final TransferirUseCase transferir;
    private final ConsultarTransferenciaUseCase consultar;

    TransferenciaController(TransferirUseCase transferir, ConsultarTransferenciaUseCase consultar) {
        this.transferir = transferir;
        this.consultar = consultar;
    }

    @PostMapping("/v1/transferencias")
    Mono<ResponseEntity<TransferenciaResponse>> crear(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                                      @Valid @RequestBody TransferenciaRequest req,
                                                      Principal usuario) {
        return Mono.defer(() -> transferir.transferir(new ComandoTransferir(
                        usuario.getName(), uuid(idempotencyKey, "Idempotency-Key"), req.cuentaOrigen(),
                        req.entidadDestino(), req.cuentaDestino(), req.tipoDocumentoDestino(),
                        req.documentoDestino(), req.valor())))
                .map(TransferenciaController::respuesta);
    }

    @GetMapping("/v1/transferencias/{id}")
    Mono<TransferenciaResponse> obtener(@PathVariable String id, Principal usuario) {
        return Mono.defer(() -> consultar.consultar(usuario.getName(), uuid(id, "id")))
                .map(TransferenciaResponse::de);
    }

    private static ResponseEntity<TransferenciaResponse> respuesta(ResultadoTransferencia r) {
        HttpStatus estado = switch (r.transferencia().estado()) {
            case APLICADA -> HttpStatus.CREATED;
            case EN_PROCESO -> HttpStatus.ACCEPTED;
            case RECHAZADA -> HttpStatus.UNPROCESSABLE_ENTITY;
            case REVERSADA -> HttpStatus.OK;
        };
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.status(estado)
                .location(URI.create("/v1/transferencias/" + r.transferencia().id()));
        if (r.repetida()) {
            respuesta.header(HEADER_REPETIDA, "true");
        }
        return respuesta.body(TransferenciaResponse.de(r.transferencia()));
    }

    private static UUID uuid(String valor, String campo) {
        try {
            return UUID.fromString(valor);
        } catch (IllegalArgumentException e) {
            throw new SolicitudInvalidaException("'" + campo + "' debe ser un UUID");
        }
    }
}
