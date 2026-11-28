package com.altavista.transferencias.application.service;

import com.altavista.transferencias.application.port.in.ConsultarExtractoUseCase;
import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.domain.exception.AccesoDenegadoException;
import com.altavista.transferencias.domain.exception.RecursoNoEncontradoException;
import com.altavista.transferencias.domain.exception.SolicitudInvalidaException;
import com.altavista.transferencias.domain.model.CursorExtracto;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.service.Enmascarar;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;

import static com.altavista.transferencias.domain.Constantes.Tiempo.COLOMBIA;

public class ExtractoService implements ConsultarExtractoUseCase {

    private final CuentaRepositorio cuentas;
    private final MovimientoRepositorio movimientos;
    private final int limiteMaximo;
    private final int diasMaximos;

    public ExtractoService(CuentaRepositorio cuentas, MovimientoRepositorio movimientos,
                           int limiteMaximo, int diasMaximos) {
        this.cuentas = cuentas;
        this.movimientos = movimientos;
        this.limiteMaximo = limiteMaximo;
        this.diasMaximos = diasMaximos;
    }

    @Override
    public Mono<PaginaMovimientos> consultar(ConsultaExtracto q) {
        return cuentas.buscar(q.cuenta())
                .switchIfEmpty(Mono.error(() -> new RecursoNoEncontradoException(
                        "Cuenta " + Enmascarar.ultimos4(q.cuenta()) + " no existe")))
                .flatMap(cuenta -> {
                    if (!cuenta.cliente().equals(q.cliente())) {
                        return Mono.error(new AccesoDenegadoException("La cuenta "
                                + Enmascarar.ultimos4(q.cuenta()) + " no pertenece al cliente autenticado"));
                    }
                    return pagina(q);
                });
    }

    private Mono<PaginaMovimientos> pagina(ConsultaExtracto q) {
        if (q.hasta().isBefore(q.desde())) {
            return Mono.error(new SolicitudInvalidaException("'desde' no puede ser posterior a 'hasta'"));
        }
        if (ChronoUnit.DAYS.between(q.desde(), q.hasta()) + 1 > diasMaximos) {
            return Mono.error(new SolicitudInvalidaException(
                    "El rango máximo por consulta es de " + diasMaximos + " días"));
        }
        int pedido = q.limite() == null ? limiteMaximo : q.limite();
        if (pedido < 1) {
            return Mono.error(new SolicitudInvalidaException("'limite' debe ser mayor a 0"));
        }
        int limite = Math.min(pedido, limiteMaximo);

        Instant desde = q.desde().atStartOfDay(COLOMBIA).toInstant();
        Instant hastaExclusivo = q.hasta().plusDays(1).atStartOfDay(COLOMBIA).toInstant();
        CursorExtracto cursor;
        try {
            cursor = q.cursor() == null || q.cursor().isBlank() ? null : decodificar(q.cursor());
        } catch (SolicitudInvalidaException e) {
            return Mono.error(e);
        }

        // Se pide una fila de más para saber si existe otra página sin ejecutar un COUNT.
        return movimientos.extracto(q.cuenta(), desde, hastaExclusivo, cursor, limite + 1)
                .map(filas -> armar(filas, limite));
    }

    private static PaginaMovimientos armar(List<Movimiento> filas, int limite) {
        if (filas.size() <= limite) {
            return new PaginaMovimientos(filas, null);
        }
        List<Movimiento> pagina = filas.subList(0, limite);
        Movimiento ultimo = pagina.get(limite - 1);
        return new PaginaMovimientos(pagina, codificar(new CursorExtracto(ultimo.fechaHora(), ultimo.id())));
    }

    static String codificar(CursorExtracto cursor) {
        String texto = cursor.fechaHora().toEpochMilli() + ":" + cursor.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(texto.getBytes(StandardCharsets.UTF_8));
    }

    static CursorExtracto decodificar(String cursor) {
        try {
            String texto = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] partes = texto.split(":");
            if (partes.length != 2) {
                throw new IllegalArgumentException();
            }
            return new CursorExtracto(Instant.ofEpochMilli(Long.parseLong(partes[0])), Long.parseLong(partes[1]));
        } catch (RuntimeException e) {
            throw new SolicitudInvalidaException("'cursor' inválido");
        }
    }
}
