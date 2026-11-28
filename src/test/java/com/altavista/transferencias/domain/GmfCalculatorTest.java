package com.altavista.transferencias.domain;

import com.altavista.transferencias.domain.service.GmfCalculator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GmfCalculatorTest {

    @Test
    void cuentaNoExentaPagaCuatroPorMilSobreTodoElValor() {
        assertThat(GmfCalculator.calcular(9_400_000, false, 9_400_000)).isEqualTo(37_600);
    }

    @Test
    void cuentaExentaDentroDelTopeNoPaga() {
        assertThat(GmfCalculator.calcular(1_000_000, true, 3_200_000)).isZero();
    }

    @Test
    void cuentaExentaPagaSoloSobreLaPorcionQueSuperaElTope() {
        // Acumulado 18.100.000 + 500.000 = 18.600.000; tope 350 UVT = 18.330.900; excedente 269.100 -> 1.076,4
        assertThat(Constantes.Gmf.TOPE_EXENTO_MES).isEqualTo(18_330_900);
        assertThat(GmfCalculator.calcular(500_000, true, 18_100_000)).isEqualTo(1_076);
    }

    @Test
    void cuentaExentaQueYaSuperoElTopePagaSobreTodoElValor() {
        assertThat(GmfCalculator.calcular(1_000_000, true, 20_000_000)).isEqualTo(4_000);
    }

    @Test
    void acumuladoExactamenteEnElTopeSigueExento() {
        assertThat(GmfCalculator.calcular(330_900, true, 18_000_000)).isZero();
    }

    @Test
    void redondeaAlPesoMasCercanoConLaMitadHaciaArriba() {
        assertThat(GmfCalculator.calcular(125, false, 0)).isEqualTo(1);   // 0,5
        assertThat(GmfCalculator.calcular(124, false, 0)).isZero();       // 0,496
        assertThat(GmfCalculator.calcular(15_800_000, false, 0)).isEqualTo(63_200);
    }
}
