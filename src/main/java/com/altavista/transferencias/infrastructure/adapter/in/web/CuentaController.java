package com.altavista.transferencias.infrastructure.adapter.in.web;

import com.altavista.transferencias.application.port.in.ConsultarExtractoUseCase;
import com.altavista.transferencias.application.port.in.ConsultarExtractoUseCase.ConsultaExtracto;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

import static com.altavista.transferencias.domain.Constantes.Web.HEADER_SIGUIENTE_CURSOR;

@RestController
class CuentaController {

    /** La página siguiente, si existe, se entrega en este encabezado para no alterar el cuerpo del contrato. */

    private final ConsultarExtractoUseCase extracto;

    CuentaController(ConsultarExtractoUseCase extracto) {
        this.extracto = extracto;
    }

    @GetMapping("/v1/cuentas/{numeroCuenta}/movimientos")
    Mono<ResponseEntity<List<MovimientoResponse>>> movimientos(
            @PathVariable String numeroCuenta,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) Integer limite,
            @RequestParam(required = false) String cursor,
            Principal usuario) {
        return extracto.consultar(new ConsultaExtracto(usuario.getName(), numeroCuenta, desde, hasta, limite, cursor))
                .map(pagina -> {
                    ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok();
                    if (pagina.siguienteCursor() != null) {
                        respuesta.header(HEADER_SIGUIENTE_CURSOR, pagina.siguienteCursor());
                    }
                    return respuesta.body(pagina.movimientos().stream().map(MovimientoResponse::de).toList());
                });
    }
}
