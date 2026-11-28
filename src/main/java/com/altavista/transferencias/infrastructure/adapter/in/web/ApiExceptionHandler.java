package com.altavista.transferencias.infrastructure.adapter.in.web;

import com.altavista.transferencias.domain.exception.AccesoDenegadoException;
import com.altavista.transferencias.domain.exception.ConflictoIdempotenciaException;
import com.altavista.transferencias.domain.exception.RecursoNoEncontradoException;
import com.altavista.transferencias.domain.exception.SolicitudInvalidaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.reactive.result.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static com.altavista.transferencias.domain.Constantes.Web.SIN_INSTANCIA;

/**
 * Errores como Problem Details (RFC 7807). Los mensajes solo contienen cuentas enmascaradas y nunca
 * reflejan el cuerpo recibido, para no filtrar documentos ni números completos.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(SolicitudInvalidaException.class)
    ProblemDetail solicitudInvalida(SolicitudInvalidaException e) {
        return problema(HttpStatus.BAD_REQUEST, "Solicitud inválida", e.getMessage());
    }

    @ExceptionHandler(AccesoDenegadoException.class)
    ProblemDetail accesoDenegado(AccesoDenegadoException e) {
        return problema(HttpStatus.FORBIDDEN, "Acceso denegado", e.getMessage());
    }

    @ExceptionHandler(RecursoNoEncontradoException.class)
    ProblemDetail noEncontrado(RecursoNoEncontradoException e) {
        return problema(HttpStatus.NOT_FOUND, "No encontrado", e.getMessage());
    }

    @ExceptionHandler(ConflictoIdempotenciaException.class)
    ProblemDetail conflicto(ConflictoIdempotenciaException e) {
        return problema(HttpStatus.CONFLICT, "Conflicto de idempotencia", e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception e) {
        LOG.error("Error no controlado: {}", e.getClass().getName());
        return problema(HttpStatus.INTERNAL_SERVER_ERROR, "Error interno", "Ocurrió un error inesperado");
    }

    private static ProblemDetail problema(HttpStatus estado, String titulo, String detalle) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(estado, detalle);
        p.setTitle(titulo);
        p.setInstance(SIN_INSTANCIA);
        return p;
    }

    /** Spring rellena 'instance' con la ruta solicitada, que puede contener el número de cuenta completo. */
    @Override
    protected Mono<ResponseEntity<Object>> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                                   HttpStatusCode status, ServerWebExchange exchange) {
        if (body instanceof ProblemDetail p && p.getInstance() == null) {
            p.setInstance(SIN_INSTANCIA);
        }
        return super.handleExceptionInternal(ex, body, headers, status, exchange);
    }
}
