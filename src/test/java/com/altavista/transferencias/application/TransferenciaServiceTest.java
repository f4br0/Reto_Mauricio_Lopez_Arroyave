package com.altavista.transferencias.application;

import com.altavista.transferencias.application.port.in.TransferirUseCase.ComandoTransferir;
import com.altavista.transferencias.application.port.in.TransferirUseCase.ResultadoTransferencia;
import com.altavista.transferencias.application.service.TransferenciaService;
import com.altavista.transferencias.domain.exception.AccesoDenegadoException;
import com.altavista.transferencias.domain.exception.ConflictoIdempotenciaException;
import com.altavista.transferencias.domain.exception.RecursoNoEncontradoException;
import com.altavista.transferencias.domain.model.CodigoRechazo;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.TipoDocumento;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransferenciaServiceTest {

    private Fakes.CuentasEnMemoria cuentas;
    private Fakes.MovimientosEnMemoria movimientos;
    private Fakes.TransferenciasEnMemoria transferencias;
    private TransferenciaService servicio;

    @BeforeEach
    void preparar() {
        cuentas = new Fakes.CuentasEnMemoria();
        movimientos = new Fakes.MovimientosEnMemoria();
        transferencias = new Fakes.TransferenciasEnMemoria();
        servicio = new TransferenciaService(cuentas, movimientos, transferencias, new Fakes.OrdenesEnMemoria(),
                new Fakes.CifradorFalso(), Fakes.SIN_TRANSACCION,
                Clock.fixed(Instant.parse("2026-11-19T15:00:00.123456Z"), ZoneOffset.UTC));
    }

    private ResultadoTransferencia transferir(ComandoTransferir comando) {
        return servicio.transferir(comando).block();
    }

    private static ComandoTransferir cmd(String cliente, String origen, String entidad, String destino, long valor) {
        return new ComandoTransferir(cliente, UUID.randomUUID(), origen, entidad, destino, TipoDocumento.CC, "71654320", valor);
    }

    @Test
    void s1_trasladoEntreCuentasDelMismoTitularNoCobraGmfNiAcumula() {
        ResultadoTransferencia r = transferir(
                cmd("C-501", "1001-0001-23", "1001", "1001-0002-41", 1_000_000));

        assertThat(r.transferencia().estado()).isEqualTo(EstadoTransferencia.APLICADA);
        assertThat(r.transferencia().gmf()).isZero();
        assertThat(r.transferencia().debitoTotal()).isEqualTo(1_000_000);
        assertThat(cuentas.datos.get("1001-0001-23").saldo()).isEqualTo(1_450_000);
        assertThat(cuentas.datos.get("1001-0001-23").debitosGravablesMes()).isEqualTo(3_200_000);
        assertThat(cuentas.datos.get("1001-0002-41").saldo()).isEqualTo(16_800_000);
        assertThat(movimientos.datos).extracting(m -> m.tipo() + "/" + m.concepto())
                .containsExactly("DEBITO/TRANSFERENCIA", "CREDITO/TRANSFERENCIA");
        assertThat(movimientos.datos).extracting(m -> m.referencia()).containsOnly(r.transferencia().referencia());
    }

    @Test
    void s2_externaDesdeCuentaExentaCobraGmfSoloSobreElExcedenteYQuedaEnProceso() {
        ResultadoTransferencia r = transferir(
                cmd("C-502", "1001-0003-87", "1007", "4455-1290-33", 500_000));

        assertThat(r.transferencia().estado()).isEqualTo(EstadoTransferencia.EN_PROCESO);
        assertThat(r.transferencia().gmf()).isEqualTo(1_076);
        assertThat(r.transferencia().debitoTotal()).isEqualTo(501_076);
        assertThat(cuentas.datos.get("1001-0003-87").saldo()).isEqualTo(18_398_924);
        assertThat(cuentas.datos.get("1001-0003-87").debitosGravablesMes()).isEqualTo(18_600_000);
        assertThat(movimientos.datos).extracting(m -> m.concepto() + ":" + m.valor())
                .containsExactly("TRANSFERENCIA:500000", "GMF:1076");
        assertThat(movimientos.datos).allMatch(m -> m.tipo() == TipoMovimiento.DEBITO);
    }

    @Test
    void s3_rechazaPorSaldoInsuficienteSiNoCubreValorMasGmfYNoMueveNada() {
        ResultadoTransferencia r = transferir(
                cmd("C-501", "1001-0002-41", "1001", "1001-0003-87", 15_800_000));

        assertThat(r.transferencia().estado()).isEqualTo(EstadoTransferencia.RECHAZADA);
        assertThat(r.transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.SALDO_INSUFICIENTE);
        assertThat(r.transferencia().gmf()).isEqualTo(63_200);
        assertThat(r.transferencia().debitoTotal()).isEqualTo(15_863_200);
        assertThat(cuentas.datos.get("1001-0002-41").saldo()).isEqualTo(15_800_000);
        assertThat(cuentas.datos.get("1001-0003-87").saldo()).isEqualTo(18_900_000);
        assertThat(movimientos.datos).isEmpty();
    }

    @Test
    void rechazaValoresFueraDeRango() {
        assertThat(transferir(cmd("C-501", "1001-0002-41", "1001", "1001-0003-87", 0))
                .transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.VALOR_INVALIDO);
        assertThat(transferir(cmd("C-501", "1001-0002-41", "1001", "1001-0003-87", 20_000_001))
                .transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.VALOR_INVALIDO);
    }

    @Test
    void rechazaSiElOrigenNoEstaActiva() {
        ResultadoTransferencia r = transferir(cmd("C-503", "1001-0004-15", "1001", "1001-0003-87", 1_000));
        assertThat(r.transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.CUENTA_NO_OPERABLE);
    }

    @Test
    void rechazaDestinoCerradoInexistenteOIgualAlOrigen() {
        assertThat(transferir(cmd("C-501", "1001-0001-23", "1001", "1001-0006-08", 1_000))
                .transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.DESTINO_INVALIDO);
        assertThat(transferir(cmd("C-501", "1001-0001-23", "1001", "1001-9999-99", 1_000))
                .transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.DESTINO_INVALIDO);
        assertThat(transferir(cmd("C-501", "1001-0001-23", "1001", "1001-0001-23", 1_000))
                .transferencia().codigoRechazo()).isEqualTo(CodigoRechazo.DESTINO_INVALIDO);
        assertThat(cuentas.datos.get("1001-0001-23").saldo()).isEqualTo(2_450_000);
    }

    @Test
    void noPermiteOperarCuentasDeOtroClienteNiInexistentes() {
        assertThatThrownBy(() -> transferir(cmd("C-502", "1001-0001-23", "1001", "1001-0002-41", 1_000)))
                .isInstanceOf(AccesoDenegadoException.class)
                .hasMessageNotContaining("1001-0001-23");
        assertThatThrownBy(() -> transferir(cmd("C-501", "1001-9999-99", "1001", "1001-0002-41", 1_000)))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .hasMessageNotContaining("1001-9999-99");
    }

    @Test
    void solicitudRepetidaConLaMismaIdempotencyKeyProduceUnaSolaTransferencia() {
        ComandoTransferir comando = cmd("C-501", "1001-0001-23", "1001", "1001-0002-41", 1_000_000);

        ResultadoTransferencia primera = transferir(comando);
        ResultadoTransferencia segunda = transferir(comando);

        assertThat(primera.repetida()).isFalse();
        assertThat(segunda.repetida()).isTrue();
        assertThat(segunda.transferencia().id()).isEqualTo(primera.transferencia().id());
        assertThat(transferencias.porId).hasSize(1);
        assertThat(cuentas.datos.get("1001-0001-23").saldo()).isEqualTo(1_450_000);
        assertThat(movimientos.datos).hasSize(2);
    }

    @Test
    void mismaIdempotencyKeyConOtroContenidoEsConflicto() {
        ComandoTransferir original = cmd("C-501", "1001-0001-23", "1001", "1001-0002-41", 1_000_000);
        transferir(original);

        ComandoTransferir distinto = new ComandoTransferir(original.cliente(), original.idempotencyKey(),
                original.cuentaOrigen(), original.entidadDestino(), original.cuentaDestino(),
                original.tipoDocumento(), original.documento(), 2_000_000);

        assertThatThrownBy(() -> transferir(distinto)).isInstanceOf(ConflictoIdempotenciaException.class);
    }

    @Test
    void guardaElDocumentoCifradoYRegistraFechaConMilisegundos() {
        ResultadoTransferencia r = transferir(cmd("C-501", "1001-0001-23", "1001", "1001-0002-41", 1_000));

        assertThat(r.transferencia().documentoCifrado()).isNotEqualTo("71654320");
        assertThat(r.transferencia().fechaHora()).isEqualTo(Instant.parse("2026-11-19T15:00:00.123Z"));
        assertThat(r.transferencia().referencia()).matches("[A-Z0-9]{20}");
    }

    @Test
    void unaTransferenciaEntreClientesInternaCobraGmfConLaMismaReferencia() {
        ResultadoTransferencia r = transferir(
                cmd("C-501", "1001-0002-41", "1001", "1001-0003-87", 1_000_000));

        assertThat(movimientos.datos).filteredOn(m -> m.concepto() == Concepto.GMF)
                .singleElement().satisfies(m -> {
                    assertThat(m.valor()).isEqualTo(4_000);
                    assertThat(m.referencia()).isEqualTo(r.transferencia().referencia());
                });
    }
}
