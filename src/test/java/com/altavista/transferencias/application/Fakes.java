package com.altavista.transferencias.application;

import com.altavista.transferencias.application.port.out.CifradorDocumentos;
import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.application.port.out.EjecutorTransaccional;
import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.Cuenta;
import com.altavista.transferencias.domain.model.CursorExtracto;
import com.altavista.transferencias.domain.model.EstadoCuenta;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.model.TipoCuenta;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import com.altavista.transferencias.domain.model.Transferencia;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Implementaciones en memoria de los puertos de salida, con los datos de la sección 4.1. */
final class Fakes {

    private Fakes() {
    }

    static final class CuentasEnMemoria implements CuentaRepositorio {
        final Map<String, Cuenta> datos = new HashMap<>();

        CuentasEnMemoria() {
            put("1001-0001-23", "C-501", TipoCuenta.AHORROS, EstadoCuenta.ACTIVA, 2_450_000, true, 3_200_000);
            put("1001-0002-41", "C-501", TipoCuenta.CORRIENTE, EstadoCuenta.ACTIVA, 15_800_000, false, 9_400_000);
            put("1001-0003-87", "C-502", TipoCuenta.AHORROS, EstadoCuenta.ACTIVA, 18_900_000, true, 18_100_000);
            put("1001-0004-15", "C-503", TipoCuenta.AHORROS, EstadoCuenta.INACTIVA, 120_000, false, 0);
            put("1001-0005-62", "C-504", TipoCuenta.RECAUDO, EstadoCuenta.ACTIVA, 742_300_000, false, 0);
            put("1001-0006-08", "C-505", TipoCuenta.AHORROS, EstadoCuenta.CERRADA, 0, false, 0);
        }

        private void put(String n, String c, TipoCuenta t, EstadoCuenta e, long saldo, boolean exenta, long acum) {
            datos.put(n, new Cuenta(n, c, t, e, saldo, exenta, acum));
        }

        @Override
        public Mono<Cuenta> buscar(String numero) {
            return Mono.defer(() -> Mono.justOrEmpty(datos.get(numero)));
        }

        @Override
        public Mono<Cuenta> buscarBloqueando(String numero) {
            return buscar(numero);
        }

        @Override
        public Mono<Void> actualizarOrigen(String numero, long nuevoSaldo, long nuevosDebitos) {
            return Mono.fromRunnable(() -> {
                Cuenta c = datos.get(numero);
                datos.put(numero, new Cuenta(numero, c.cliente(), c.tipo(), c.estado(), nuevoSaldo, c.exentaGmf(), nuevosDebitos));
            });
        }

        @Override
        public Mono<Boolean> acreditar(String numero, long valor) {
            return Mono.fromSupplier(() -> {
                Cuenta c = datos.get(numero);
                if (c == null || c.estado() == EstadoCuenta.CERRADA) {
                    return false;
                }
                datos.put(numero, new Cuenta(numero, c.cliente(), c.tipo(), c.estado(), c.saldo() + valor,
                        c.exentaGmf(), c.debitosGravablesMes()));
                return true;
            });
        }
    }

    static final class MovimientosEnMemoria implements MovimientoRepositorio {
        final List<Movimiento> datos = new ArrayList<>();
        private long secuencia = 100;

        void cargar(long id, String cuenta, String fechaConOffset, TipoMovimiento tipo, Concepto concepto, long valor, String ref) {
            datos.add(new Movimiento(id, cuenta, OffsetDateTime.parse(fechaConOffset).toInstant(), tipo, concepto, valor, ref));
        }

        @Override
        public Mono<Void> guardar(Movimiento m) {
            return Mono.fromRunnable(() -> datos.add(new Movimiento(secuencia++, m.cuenta(), m.fechaHora(), m.tipo(),
                    m.concepto(), m.valor(), m.referencia())));
        }

        @Override
        public Mono<List<Movimiento>> extracto(String cuenta, Instant desde, Instant hasta, CursorExtracto despuesDe, int limite) {
            return Mono.fromSupplier(() -> datos.stream()
                    .filter(m -> m.cuenta().equals(cuenta))
                    .filter(m -> !m.fechaHora().isBefore(desde) && m.fechaHora().isBefore(hasta))
                    .filter(m -> despuesDe == null
                            || m.fechaHora().isAfter(despuesDe.fechaHora())
                            || (m.fechaHora().equals(despuesDe.fechaHora()) && m.id() > despuesDe.id()))
                    .sorted(Comparator.comparing(Movimiento::fechaHora).thenComparing(Movimiento::id))
                    .limit(limite)
                    .toList());
        }
    }

    static final class TransferenciasEnMemoria implements TransferenciaRepositorio {
        final Map<UUID, Transferencia> porId = new HashMap<>();

        @Override
        public Mono<Void> guardar(Transferencia t) {
            return Mono.fromRunnable(() -> porId.put(t.id(), t));
        }

        @Override
        public Mono<Transferencia> buscarPorId(UUID id) {
            return Mono.defer(() -> Mono.justOrEmpty(porId.get(id)));
        }

        @Override
        public Mono<Transferencia> buscarPorIdempotencyKey(UUID key) {
            return Mono.defer(() -> Mono.justOrEmpty(
                    porId.values().stream().filter(t -> t.idempotencyKey().equals(key)).findFirst()));
        }
    }

    static final class CifradorFalso implements CifradorDocumentos {
        @Override
        public String cifrar(String textoPlano) {
            return "enc:" + textoPlano;
        }

        @Override
        public String descifrar(String textoCifrado) {
            return textoCifrado.substring(4);
        }
    }

    static final EjecutorTransaccional SIN_TRANSACCION = new EjecutorTransaccional() {
        @Override
        public <T> Mono<T> ejecutar(Supplier<Mono<T>> accion) {
            return Mono.defer(accion);
        }
    };
}
