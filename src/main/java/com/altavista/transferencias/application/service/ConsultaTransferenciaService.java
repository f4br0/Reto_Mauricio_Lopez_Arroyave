package com.altavista.transferencias.application.service;

import com.altavista.transferencias.application.port.in.ConsultarTransferenciaUseCase;
import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.domain.exception.AccesoDenegadoException;
import com.altavista.transferencias.domain.exception.RecursoNoEncontradoException;
import com.altavista.transferencias.domain.model.Transferencia;
import reactor.core.publisher.Mono;

import java.util.UUID;

public class ConsultaTransferenciaService implements ConsultarTransferenciaUseCase {

    private final TransferenciaRepositorio transferencias;

    public ConsultaTransferenciaService(TransferenciaRepositorio transferencias) {
        this.transferencias = transferencias;
    }

    @Override
    public Mono<Transferencia> consultar(String cliente, UUID id) {
        return transferencias.buscarPorId(id)
                .switchIfEmpty(Mono.error(() -> new RecursoNoEncontradoException("Transferencia no encontrada")))
                .map(t -> {
                    if (!t.cliente().equals(cliente)) {
                        throw new AccesoDenegadoException("La transferencia no pertenece al cliente autenticado");
                    }
                    return t;
                });
    }
}
