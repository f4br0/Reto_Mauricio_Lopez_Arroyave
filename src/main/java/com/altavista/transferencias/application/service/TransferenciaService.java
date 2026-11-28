package com.altavista.transferencias.application.service;

import com.altavista.transferencias.application.port.in.TransferirUseCase;
import com.altavista.transferencias.application.port.out.CifradorDocumentos;
import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.application.port.out.EjecutorTransaccional;
import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio;
import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.domain.exception.AccesoDenegadoException;
import com.altavista.transferencias.domain.exception.ConflictoIdempotenciaException;
import com.altavista.transferencias.domain.exception.RecursoNoEncontradoException;
import com.altavista.transferencias.domain.model.CodigoRechazo;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.Cuenta;
import com.altavista.transferencias.domain.model.EstadoCuenta;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import com.altavista.transferencias.domain.model.Transferencia;
import com.altavista.transferencias.domain.service.Enmascarar;
import com.altavista.transferencias.domain.service.GmfCalculator;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.altavista.transferencias.domain.Constantes.Transferencia.ENTIDAD_COOPERATIVA;
import static com.altavista.transferencias.domain.Constantes.Transferencia.LONGITUD_SUFIJO_REFERENCIA;
import static com.altavista.transferencias.domain.Constantes.Transferencia.PREFIJO_REFERENCIA;
import static com.altavista.transferencias.domain.Constantes.Transferencia.VALOR_MAXIMO;
import static com.altavista.transferencias.domain.Constantes.Transferencia.VALOR_MINIMO;

public class TransferenciaService implements TransferirUseCase {

    private final CuentaRepositorio cuentas;
    private final MovimientoRepositorio movimientos;
    private final TransferenciaRepositorio transferencias;
    private final OrdenRipiRepositorio ordenes;
    private final CifradorDocumentos cifrador;
    private final EjecutorTransaccional transaccion;
    private final Clock reloj;

    public TransferenciaService(CuentaRepositorio cuentas, MovimientoRepositorio movimientos,
                                TransferenciaRepositorio transferencias, OrdenRipiRepositorio ordenes,
                                CifradorDocumentos cifrador, EjecutorTransaccional transaccion, Clock reloj) {
        this.cuentas = cuentas;
        this.movimientos = movimientos;
        this.transferencias = transferencias;
        this.ordenes = ordenes;
        this.cifrador = cifrador;
        this.transaccion = transaccion;
        this.reloj = reloj;
    }

    @Override
    public Mono<ResultadoTransferencia> transferir(ComandoTransferir comando) {
        return transaccion.ejecutar(() -> procesar(comando));
    }

    private Mono<ResultadoTransferencia> procesar(ComandoTransferir c) {
        // El bloqueo de la cuenta origen serializa a un mismo cliente que opera desde varios canales
        // y también a los reintentos con la misma Idempotency-Key.
        return cuentas.buscarBloqueando(c.cuentaOrigen())
                .switchIfEmpty(Mono.error(() -> new RecursoNoEncontradoException(
                        "Cuenta origen " + Enmascarar.ultimos4(c.cuentaOrigen()) + " no existe")))
                .flatMap(origen -> {
                    if (!origen.cliente().equals(c.cliente())) {
                        return Mono.error(new AccesoDenegadoException("La cuenta "
                                + Enmascarar.ultimos4(c.cuentaOrigen()) + " no pertenece al cliente autenticado"));
                    }
                    return transferencias.buscarPorIdempotencyKey(c.idempotencyKey())
                            .map(previa -> repetir(previa, c))
                            .switchIfEmpty(Mono.defer(() -> nueva(c, origen)));
                });
    }

    private ResultadoTransferencia repetir(Transferencia previa, ComandoTransferir c) {
        if (!esMismaSolicitud(previa, c)) {
            throw new ConflictoIdempotenciaException("La Idempotency-Key ya se usó con una solicitud diferente");
        }
        return new ResultadoTransferencia(previa, true);
    }

    private Mono<ResultadoTransferencia> nueva(ComandoTransferir c, Cuenta origen) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MILLIS);
        UUID id = UUID.randomUUID();

        if (c.valor() < VALOR_MINIMO || c.valor() > VALOR_MAXIMO) {
            return rechazar(c, id, ahora, CodigoRechazo.VALOR_INVALIDO, 0, 0);
        }
        if (origen.estado() != EstadoCuenta.ACTIVA) {
            return rechazar(c, id, ahora, CodigoRechazo.CUENTA_NO_OPERABLE, 0, 0);
        }
        if (!ENTIDAD_COOPERATIVA.equals(c.entidadDestino())) {
            return aplicar(c, origen, null, id, ahora);
        }
        return cuentas.buscar(c.cuentaDestino())
                .filter(d -> d.estado() != EstadoCuenta.CERRADA && !d.numero().equals(origen.numero()))
                .flatMap(d -> aplicar(c, origen, d, id, ahora))
                .switchIfEmpty(Mono.defer(() -> rechazar(c, id, ahora, CodigoRechazo.DESTINO_INVALIDO, 0, 0)));
    }

    /** {@code destino} es null cuando la entidad destino es externa. */
    private Mono<ResultadoTransferencia> aplicar(ComandoTransferir c, Cuenta origen, Cuenta destino,
                                                 UUID id, Instant ahora) {
        boolean interna = destino != null;
        boolean traslado = interna && destino.cliente().equals(origen.cliente());
        long gmf = traslado ? 0
                : GmfCalculator.calcular(c.valor(), origen.aplicaExencionGmf(), origen.debitosGravablesMes());
        long debitoTotal = Math.addExact(c.valor(), gmf);

        if (origen.saldo() < debitoTotal) {
            return rechazar(c, id, ahora, CodigoRechazo.SALDO_INSUFICIENTE, gmf, debitoTotal);
        }
        Mono<Boolean> credito = interna ? cuentas.acreditar(destino.numero(), c.valor()) : Mono.just(true);
        return credito.flatMap(acreditada -> acreditada
                ? registrar(c, origen, destino, id, ahora, traslado, gmf, debitoTotal)
                : rechazar(c, id, ahora, CodigoRechazo.DESTINO_INVALIDO, 0, 0));
    }

    private Mono<ResultadoTransferencia> registrar(ComandoTransferir c, Cuenta origen, Cuenta destino, UUID id,
                                                   Instant ahora, boolean traslado, long gmf, long debitoTotal) {
        boolean interna = destino != null;
        String referencia = referencia(id);
        long nuevoAcumulado = traslado ? origen.debitosGravablesMes()
                : Math.addExact(origen.debitosGravablesMes(), c.valor());

        Mono<Void> escritura = cuentas.actualizarOrigen(origen.numero(), origen.saldo() - debitoTotal, nuevoAcumulado)
                .then(movimientos.guardar(new Movimiento(null, origen.numero(), ahora, TipoMovimiento.DEBITO,
                        Concepto.TRANSFERENCIA, c.valor(), referencia)));
        if (gmf > 0) {
            escritura = escritura.then(movimientos.guardar(new Movimiento(null, origen.numero(), ahora,
                    TipoMovimiento.DEBITO, Concepto.GMF, gmf, referencia)));
        }
        if (interna) {
            escritura = escritura.then(movimientos.guardar(new Movimiento(null, destino.numero(), ahora,
                    TipoMovimiento.CREDITO, Concepto.TRANSFERENCIA, c.valor(), referencia)));
        }

        EstadoTransferencia estado = interna ? EstadoTransferencia.APLICADA : EstadoTransferencia.EN_PROCESO;
        Transferencia t = nueva(c, id, ahora, gmf, debitoTotal, estado, null);
        return escritura.then(Mono.defer(() -> transferencias.guardar(t)))
                .then(Mono.defer(() -> interna ? Mono.<Void>empty() : ordenes.encolar(id, ahora)))
                .thenReturn(new ResultadoTransferencia(t, false));
    }

    private Mono<ResultadoTransferencia> rechazar(ComandoTransferir c, UUID id, Instant ahora, CodigoRechazo codigo,
                                                  long gmf, long debitoTotal) {
        Transferencia t = nueva(c, id, ahora, gmf, debitoTotal, EstadoTransferencia.RECHAZADA, codigo);
        return transferencias.guardar(t).thenReturn(new ResultadoTransferencia(t, false));
    }

    private Transferencia nueva(ComandoTransferir c, UUID id, Instant ahora, long gmf, long debitoTotal,
                                EstadoTransferencia estado, CodigoRechazo codigo) {
        return new Transferencia(id, referencia(id), c.idempotencyKey(), c.cliente(), c.cuentaOrigen(),
                c.entidadDestino(), c.cuentaDestino(), c.tipoDocumento(), cifrador.cifrar(c.documento()),
                c.valor(), gmf, debitoTotal, estado, codigo, ahora);
    }

    /** 20 caracteres alfanuméricos: cabe en la referencia de RIPI (1 a 20) y no se repite en la práctica. */
    private static String referencia(UUID id) {
        return PREFIJO_REFERENCIA + id.toString().replace("-", "").substring(0, LONGITUD_SUFIJO_REFERENCIA).toUpperCase();
    }

    private boolean esMismaSolicitud(Transferencia t, ComandoTransferir c) {
        return t.cliente().equals(c.cliente())
                && t.cuentaOrigen().equals(c.cuentaOrigen())
                && t.entidadDestino().equals(c.entidadDestino())
                && t.cuentaDestino().equals(c.cuentaDestino())
                && t.tipoDocumento() == c.tipoDocumento()
                && t.valor() == c.valor()
                && cifrador.descifrar(t.documentoCifrado()).equals(c.documento());
    }
}
