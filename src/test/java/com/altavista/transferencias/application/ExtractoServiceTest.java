package com.altavista.transferencias.application;

import com.altavista.transferencias.application.port.in.ConsultarExtractoUseCase.ConsultaExtracto;
import com.altavista.transferencias.application.port.in.ConsultarExtractoUseCase.PaginaMovimientos;
import com.altavista.transferencias.application.service.ExtractoService;
import com.altavista.transferencias.domain.exception.AccesoDenegadoException;
import com.altavista.transferencias.domain.exception.SolicitudInvalidaException;
import com.altavista.transferencias.domain.model.Concepto;
import com.altavista.transferencias.domain.model.Movimiento;
import com.altavista.transferencias.domain.model.TipoMovimiento;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExtractoServiceTest {

    private Fakes.MovimientosEnMemoria movimientos;
    private ExtractoService servicio;

    @BeforeEach
    void preparar() {
        movimientos = new Fakes.MovimientosEnMemoria();
        movimientos.cargar(10, "1001-0005-62", "2026-11-18T23:58:00-05:00", TipoMovimiento.CREDITO, Concepto.RECAUDO, 89_000, "REC-9918231");
        movimientos.cargar(11, "1001-0005-62", "2026-11-18T23:58:00-05:00", TipoMovimiento.CREDITO, Concepto.RECAUDO, 145_500, "REC-9918232");
        movimientos.cargar(12, "1001-0005-62", "2026-11-18T23:59:00-05:00", TipoMovimiento.CREDITO, Concepto.RECAUDO, 62_300, "REC-9918233");
        movimientos.cargar(13, "1001-0005-62", "2026-11-19T00:01:00-05:00", TipoMovimiento.CREDITO, Concepto.RECAUDO, 230_000, "REC-9918234");
        movimientos.cargar(1, "1001-0001-23", "2026-11-02T08:14:00-05:00", TipoMovimiento.CREDITO, Concepto.ABONO_NOMINA, 4_200_000, "NOM-77120");
        servicio = new ExtractoService(new Fakes.CuentasEnMemoria(), movimientos, 500, 31);
    }

    private PaginaMovimientos consultar(String cliente, String cuenta, String desde, String hasta, Integer limite, String cursor) {
        return servicio.consultar(new ConsultaExtracto(cliente, cuenta, LocalDate.parse(desde), LocalDate.parse(hasta), limite, cursor)).block();
    }

    @Test
    void losDiasSeInterpretanEnHoraDeColombiaYElRecaudoDeMedianocheCaeEnSuDia() {
        assertThat(consultar("C-504", "1001-0005-62", "2026-11-18", "2026-11-18", null, null).movimientos())
                .extracting(Movimiento::id).containsExactly(10L, 11L, 12L);
        assertThat(consultar("C-504", "1001-0005-62", "2026-11-19", "2026-11-19", null, null).movimientos())
                .extracting(Movimiento::id).containsExactly(13L);
    }

    @Test
    void pagina_porCursorSinRepetirNiSaltarFilasConMismaFechaHora() {
        List<Long> ids = new ArrayList<>();
        String cursor = null;
        int paginas = 0;
        do {
            PaginaMovimientos pagina = consultar("C-504", "1001-0005-62", "2026-11-01", "2026-11-30", 1, cursor);
            pagina.movimientos().forEach(m -> ids.add(m.id()));
            cursor = pagina.siguienteCursor();
            paginas++;
        } while (cursor != null);

        assertThat(ids).containsExactly(10L, 11L, 12L, 13L);
        assertThat(paginas).isEqualTo(4);
    }

    @Test
    void laUltimaPaginaNoTraeCursor() {
        assertThat(consultar("C-504", "1001-0005-62", "2026-11-01", "2026-11-30", 4, null).siguienteCursor()).isNull();
        assertThat(consultar("C-504", "1001-0005-62", "2026-11-01", "2026-11-30", 3, null).siguienteCursor()).isNotNull();
    }

    @Test
    void limiteSuperiorAlMaximoSeAcotaYElDefectoEsElMaximo() {
        ExtractoService conTope = new ExtractoService(new Fakes.CuentasEnMemoria(), movimientos, 2, 31);
        assertThat(conTope.consultar(new ConsultaExtracto("C-504", "1001-0005-62",
                LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), 1000, null)).block().movimientos()).hasSize(2);
        assertThat(conTope.consultar(new ConsultaExtracto("C-504", "1001-0005-62",
                LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, null)).block().movimientos()).hasSize(2);
    }

    @Test
    void rechazaRangosYParametrosInvalidos() {
        assertThatThrownBy(() -> consultar("C-504", "1001-0005-62", "2026-11-19", "2026-11-18", null, null))
                .isInstanceOf(SolicitudInvalidaException.class);
        assertThatThrownBy(() -> consultar("C-504", "1001-0005-62", "2026-10-01", "2026-11-01", null, null))
                .isInstanceOf(SolicitudInvalidaException.class);
        assertThatThrownBy(() -> consultar("C-504", "1001-0005-62", "2026-11-01", "2026-11-30", 0, null))
                .isInstanceOf(SolicitudInvalidaException.class);
        assertThatThrownBy(() -> consultar("C-504", "1001-0005-62", "2026-11-01", "2026-11-30", null, "no-es-un-cursor"))
                .isInstanceOf(SolicitudInvalidaException.class);
    }

    @Test
    void mesCompletoDe31DiasEsValido() {
        assertThat(consultar("C-504", "1001-0005-62", "2026-10-01", "2026-10-31", null, null).movimientos()).isEmpty();
    }

    @Test
    void soloElTitularVeLosMovimientosDeSuCuenta() {
        assertThatThrownBy(() -> consultar("C-501", "1001-0005-62", "2026-11-01", "2026-11-30", null, null))
                .isInstanceOf(AccesoDenegadoException.class)
                .hasMessageNotContaining("1001-0005-62");
    }
}
