package com.altavista.transferencias.application.service;

import com.altavista.transferencias.application.port.in.DespacharOrdenesUseCase;
import com.altavista.transferencias.application.port.out.CifradorDocumentos;
import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.application.port.out.EjecutorTransaccional;
import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio;
import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio.Estado;
import com.altavista.transferencias.application.port.out.RipiCliente;
import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.domain.exception.RipiFalloException;
import com.altavista.transferencias.domain.exception.RipiNoDisponibleException;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.model.OrdenPendiente;
import com.altavista.transferencias.domain.model.OrdenRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi.Resultado;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import com.altavista.transferencias.domain.model.Transferencia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static com.altavista.transferencias.domain.Constantes.Transferencia.ENTIDAD_COOPERATIVA;

/**
 * Envía a RIPI las órdenes encoladas junto con el débito. Reenviar con la misma referencia es seguro porque RIPI
 * responde 409 con el resultado original; por eso un timeout nunca se traduce en reverso, solo en reintento.
 */
public class DespachadorOrdenesService implements DespacharOrdenesUseCase {

    private static final Logger LOG = LoggerFactory.getLogger(DespachadorOrdenesService.class);

    /**
     * @param reintentos        fallos (timeout o error) tolerados antes de dejar la orden para revisión
     * @param backoffBase       espera tras el primer fallo; se duplica en cada uno
     * @param esperaNoDisponible espera tras un 503 o circuito abierto, que no consume reintentos
     * @param arrendamiento     tiempo que una orden reclamada queda reservada mientras se procesa
     */
    public record Configuracion(int reintentos, Duration backoffBase, Duration esperaNoDisponible,
                                Duration arrendamiento, int lote, int concurrencia) {
    }

    private final OrdenRipiRepositorio ordenes;
    private final TransferenciaRepositorio transferencias;
    private final CuentaRepositorio cuentas;
    private final MovimientoRepositorio movimientos;
    private final CifradorDocumentos cifrador;
    private final RipiCliente ripi;
    private final EjecutorTransaccional transaccion;
    private final Clock reloj;
    private final Configuracion config;

    public DespachadorOrdenesService(OrdenRipiRepositorio ordenes, TransferenciaRepositorio transferencias,
                                     CuentaRepositorio cuentas, MovimientoRepositorio movimientos,
                                     CifradorDocumentos cifrador, RipiCliente ripi,
                                     EjecutorTransaccional transaccion, Clock reloj, Configuracion config) {
        this.ordenes = ordenes;
        this.transferencias = transferencias;
        this.cuentas = cuentas;
        this.movimientos = movimientos;
        this.cifrador = cifrador;
        this.ripi = ripi;
        this.transaccion = transaccion;
        this.reloj = reloj;
        this.config = config;
    }

    @Override
    public Mono<Long> despachar() {
        Instant ahora = reloj.instant();
        return ordenes.reclamarVencidas(ahora, ahora.plus(config.arrendamiento()), config.lote())
                .flatMap(orden -> procesar(orden).thenReturn(orden), config.concurrencia())
                .count();
    }

    private Mono<Void> procesar(OrdenPendiente orden) {
        return transferencias.buscarPorId(orden.transferenciaId())
                .flatMap(t -> t.estado() == EstadoTransferencia.EN_PROCESO
                        ? enviar(orden, t)
                        : ordenes.cerrar(t.id(), Estado.ENVIADA))
                .onErrorResume(e -> {
                    // La orden sigue arrendada y vuelve a vencer sola; no se registra el mensaje por si trae datos.
                    LOG.error("Error procesando la orden de la transferencia {}: {}", orden.transferenciaId(),
                            e.getClass().getSimpleName());
                    return Mono.empty();
                });
    }

    private Mono<Void> enviar(OrdenPendiente pendiente, Transferencia t) {
        OrdenRipi orden = new OrdenRipi(t.referencia(), ENTIDAD_COOPERATIVA, t.cuentaOrigen(), t.entidadDestino(),
                t.cuentaDestino(), t.tipoDocumento(), cifrador.descifrar(t.documentoCifrado()), t.valor());
        return ripi.enviar(orden)
                .flatMap(respuesta -> resolver(t, respuesta))
                .onErrorResume(RipiNoDisponibleException.class, e -> pausar(pendiente, t))
                .onErrorResume(RipiFalloException.class, e -> fallar(pendiente, t));
    }

    private Mono<Void> resolver(Transferencia t, RespuestaRipi respuesta) {
        return transaccion.ejecutar(() -> cuentas.buscarBloqueando(t.cuentaOrigen())
                .flatMap(origen -> transferencias.buscarPorId(t.id())
                        .filter(actual -> actual.estado() == EstadoTransferencia.EN_PROCESO)
                        .flatMap(actual -> respuesta.resultado() == Resultado.ACEPTADA
                                ? transferencias.actualizarEstado(t.id(), EstadoTransferencia.APLICADA)
                                : revertir(t, origen.saldo(), origen.debitosGravablesMes())))
                .then(Mono.defer(() -> ordenes.cerrar(t.id(), Estado.ENVIADA))));
    }

    /** Devuelve el débito total con movimientos de reverso; los movimientos originales no se tocan. */
    private Mono<Void> revertir(Transferencia t, long saldo, long debitosGravablesMes) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MILLIS);
        Mono<Void> escritura = cuentas.actualizarOrigen(t.cuentaOrigen(), Math.addExact(saldo, t.debitoTotal()),
                        Math.max(0, debitosGravablesMes - t.valor()))
                .then(movimientos.guardar(reverso(t, ahora, t.valor())));
        if (t.gmf() > 0) {
            escritura = escritura.then(movimientos.guardar(reverso(t, ahora, t.gmf())));
        }
        return escritura.then(Mono.defer(() -> transferencias.actualizarEstado(t.id(), EstadoTransferencia.REVERSADA)));
    }

    private Movimiento reverso(Transferencia t, Instant ahora, long valor) {
        return new Movimiento(null, t.cuentaOrigen(), ahora, TipoMovimiento.CREDITO, Concepto.REVERSO, valor,
                t.referencia());
    }

    private Mono<Void> pausar(OrdenPendiente orden, Transferencia t) {
        LOG.warn("RIPI no disponible; la orden {} se reintentará más tarde", t.referencia());
        return ordenes.reprogramar(orden.transferenciaId(), orden.intentos(),
                reloj.instant().plus(config.esperaNoDisponible()));
    }

    private Mono<Void> fallar(OrdenPendiente orden, Transferencia t) {
        int intentos = orden.intentos() + 1;
        if (intentos > config.reintentos()) {
            LOG.error("La orden {} agotó {} reintentos y queda EN_PROCESO para revisión", t.referencia(),
                    config.reintentos());
            return ordenes.cerrar(orden.transferenciaId(), Estado.AGOTADA);
        }
        Duration espera = config.backoffBase().multipliedBy(1L << (intentos - 1));
        LOG.warn("Fallo al enviar la orden {} (intento {}); reintento en {} ms", t.referencia(), intentos,
                espera.toMillis());
        return ordenes.reprogramar(orden.transferenciaId(), intentos, reloj.instant().plus(espera));
    }
}
