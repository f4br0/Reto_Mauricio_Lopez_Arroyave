package com.altavista.transferencias.domain.service;

import static com.altavista.transferencias.domain.Constantes.Gmf.DIVISOR_MIL;
import static com.altavista.transferencias.domain.Constantes.Gmf.MITAD_DIVISOR_MIL;
import static com.altavista.transferencias.domain.Constantes.Gmf.TARIFA_POR_MIL;
import static com.altavista.transferencias.domain.Constantes.Gmf.TOPE_EXENTO_MES;

/** Regla del GMF: 4 por mil del débito gravado, redondeado al peso más cercano, con tope de exención de 350 UVT al mes. */
public final class GmfCalculator {

    private GmfCalculator() {
    }

    /**
     * @param valor              débito gravable actual
     * @param exenta             la cuenta aplica exención
     * @param acumuladoPrevio    débitos gravables del mes antes de este débito
     */
    public static long calcular(long valor, boolean exenta, long acumuladoPrevio) {
        long gravado = valor;
        if (exenta) {
            long acumuladoConActual = Math.addExact(acumuladoPrevio, valor);
            if (acumuladoConActual <= TOPE_EXENTO_MES) {
                return 0;
            }
            gravado = Math.min(valor, acumuladoConActual - TOPE_EXENTO_MES);
        }
        // Aritmética entera: (x * 4 / 1000) redondeado half-up sin pasar por punto flotante
        return (Math.multiplyExact(gravado, TARIFA_POR_MIL) + MITAD_DIVISOR_MIL) / DIVISOR_MIL;
    }
}
