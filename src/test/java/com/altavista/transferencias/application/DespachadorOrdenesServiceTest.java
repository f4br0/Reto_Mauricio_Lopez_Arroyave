package com.altavista.transferencias.application;

import com.altavista.transferencias.application.port.in.TransferirUseCase.ComandoTransferir;
import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio.Estado;
import com.altavista.transferencias.application.service.DespachadorOrdenesService;
import com.altavista.transferencias.application.service.DespachadorOrdenesService.Configuracion;
import com.altavista.transferencias.application.service.TransferenciaService;
import com.altavista.transferencias.domain.exception.RipiFalloException;
import com.altavista.transferencias.domain.exception.RipiNoDisponibleException;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.RespuestaRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi.Resultado;
import com.altavista.transferencias.domain.model.TipoDocumento;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import com.altavista.transferencias.domain.model.Transferencia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DespachadorOrdenesServiceTest {

    private static final String ORIGEN = "1001-0003-87";

    /** Reloj que avanza solo cuando el test lo pide, para recorrer los backoffs sin esperar. */
    private static final class RelojManual extends Clock {
        private Instant ahora = Instant.parse("2026-11-19T15:00:00Z");

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ahora;
        }
    }

    private Fakes.CuentasEnMemoria cuentas;
    private Fakes.MovimientosEnMemoria movimientos;
    private Fakes.TransferenciasEnMemoria transferencias;
    private Fakes.OrdenesEnMemoria ordenes;
    private Fakes.RipiFalso ripi;
    private RelojManual reloj;
    private DespachadorOrdenesService despachador;
    private Transferencia s2;

    @BeforeEach
    void preparar() {
        cuentas = new Fakes.CuentasEnMemoria();
        movimientos = new Fakes.MovimientosEnMemoria();
        transferencias = new Fakes.TransferenciasEnMemoria();
        ordenes = new Fakes.OrdenesEnMemoria();
        ripi = new Fakes.RipiFalso();
        reloj = new RelojManual();
        Fakes.CifradorFalso cifrador = new Fakes.CifradorFalso();
        TransferenciaService servicio = new TransferenciaService(cuentas, movimientos, transferencias, ordenes,
                cifrador, Fakes.SIN_TRANSACCION, reloj);
        despachador = new DespachadorOrdenesService(ordenes, transferencias, cuentas, movimientos, cifrador, ripi,
                Fakes.SIN_TRANSACCION, reloj,
                new Configuracion(5, Duration.ofSeconds(2), Duration.ofSeconds(30), Duration.ofSeconds(60), 20, 4));
        s2 = servicio.transferir(new ComandoTransferir("C-502", UUID.randomUUID(), ORIGEN, "1007", "4455-1290-33",
                TipoDocumento.CC, "1017234567", 500_000)).block().transferencia();
    }

    private static Mono<RespuestaRipi> respuesta(String referencia, Resultado resultado, String motivo) {
        return Mono.just(new RespuestaRipi(referencia, resultado, motivo));
    }

    private Transferencia actual() {
        return transferencias.porId.get(s2.id());
    }

    private Estado estadoOrden() {
        return ordenes.datos.get(s2.id()).estado();
    }

    @Test
    void laTransferenciaExternaQuedaEncoladaEnLaMismaOperacionDelDebito() {
        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.EN_PROCESO);
        assertThat(estadoOrden()).isEqualTo(Estado.PENDIENTE);
    }

    @Test
    void ordenAceptadaDejaLaTransferenciaAplicadaYEnviaLosDatosCompletosUnaSolaVez() {
        ripi.responde(() -> respuesta(s2.referencia(), Resultado.ACEPTADA, null));

        assertThat(despachador.despachar().block()).isEqualTo(1);
        assertThat(despachador.despachar().block()).isZero();

        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.APLICADA);
        assertThat(estadoOrden()).isEqualTo(Estado.ENVIADA);
        assertThat(ripi.recibidas).singleElement().satisfies(o -> {
            assertThat(o.referencia()).isEqualTo(s2.referencia()).hasSizeLessThanOrEqualTo(20);
            assertThat(o.entidadOrigen()).isEqualTo("1001");
            assertThat(o.cuentaOrigen()).isEqualTo(ORIGEN);
            assertThat(o.entidadDestino()).isEqualTo("1007");
            assertThat(o.documento()).isEqualTo("1017234567");
            assertThat(o.valor()).isEqualTo(500_000);
            assertThat(o.toString()).doesNotContain("1017234567").doesNotContain(ORIGEN);
        });
        assertThat(cuentas.datos.get(ORIGEN).saldo()).isEqualTo(18_398_924);
    }

    @Test
    void ordenRechazadaReversaValorYGmfConMovimientosNuevosYQuedaReversada() {
        ripi.responde(() -> respuesta(s2.referencia(), Resultado.RECHAZADA, "CUENTA_DESTINO_INEXISTENTE"));

        despachador.despachar().block();

        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.REVERSADA);
        assertThat(cuentas.datos.get(ORIGEN).saldo()).isEqualTo(18_900_000);
        assertThat(cuentas.datos.get(ORIGEN).debitosGravablesMes()).isEqualTo(18_100_000);
        assertThat(movimientos.datos).extracting(m -> m.tipo() + "/" + m.concepto() + ":" + m.valor())
                .containsExactly("DEBITO/TRANSFERENCIA:500000", "DEBITO/GMF:1076",
                        "CREDITO/REVERSO:500000", "CREDITO/REVERSO:1076");
        assertThat(movimientos.datos).extracting(m -> m.referencia()).containsOnly(s2.referencia());
        assertThat(estadoOrden()).isEqualTo(Estado.ENVIADA);
    }

    @Test
    void unTimeoutNuncaReversaYElReintentoUsaLaMismaReferencia() {
        ripi.responde(() -> Mono.error(new RipiFalloException("timeout", null)))
                .responde(() -> respuesta(s2.referencia(), Resultado.ACEPTADA, null));

        despachador.despachar().block();
        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.EN_PROCESO);
        assertThat(cuentas.datos.get(ORIGEN).saldo()).isEqualTo(18_398_924);
        assertThat(despachador.despachar().block()).as("aún dentro del backoff").isZero();

        reloj.avanzar(Duration.ofSeconds(2));
        assertThat(despachador.despachar().block()).isEqualTo(1);

        assertThat(ripi.recibidas).extracting(o -> o.referencia()).containsExactly(s2.referencia(), s2.referencia());
        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.APLICADA);
    }

    @Test
    void trasAgotarLosReintentosQuedaEnProcesoParaRevisionSinReversar() {
        for (int i = 0; i < 6; i++) {
            ripi.responde(() -> Mono.error(new RipiFalloException("timeout", null)));
        }

        for (int i = 0; i < 8; i++) {
            despachador.despachar().block();
            reloj.avanzar(Duration.ofMinutes(5));
        }

        assertThat(ripi.recibidas).hasSize(6);
        assertThat(estadoOrden()).isEqualTo(Estado.AGOTADA);
        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.EN_PROCESO);
        assertThat(cuentas.datos.get(ORIGEN).saldo()).isEqualTo(18_398_924);
        assertThat(movimientos.datos).noneMatch(m -> m.concepto() == Concepto.REVERSO);
    }

    @Test
    void elMantenimientoDeRipiNoConsumeReintentos() {
        for (int i = 0; i < 10; i++) {
            ripi.responde(() -> Mono.error(new RipiNoDisponibleException("503", null)));
        }

        for (int i = 0; i < 10; i++) {
            despachador.despachar().block();
            reloj.avanzar(Duration.ofMinutes(5));
        }

        assertThat(ripi.recibidas).hasSize(10);
        assertThat(ordenes.datos.get(s2.id()).intentos()).isZero();
        assertThat(estadoOrden()).isEqualTo(Estado.PENDIENTE);
        assertThat(actual().estado()).isEqualTo(EstadoTransferencia.EN_PROCESO);
    }
}
