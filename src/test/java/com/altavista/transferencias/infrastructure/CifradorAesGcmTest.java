package com.altavista.transferencias.infrastructure;

import com.altavista.transferencias.infrastructure.adapter.out.crypto.CifradorAesGcm;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CifradorAesGcmTest {

    private static final String CLAVE = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

    @Test
    void cifraYDescifraSinExponerElTextoPlano() {
        CifradorAesGcm cifrador = new CifradorAesGcm(CLAVE);

        String cifrado = cifrador.cifrar("1017234567");

        assertThat(cifrado).doesNotContain("1017234567");
        assertThat(cifrador.descifrar(cifrado)).isEqualTo("1017234567");
    }

    @Test
    void elMismoTextoProduceCifradosDistintosPorIvAleatorio() {
        CifradorAesGcm cifrador = new CifradorAesGcm(CLAVE);
        assertThat(cifrador.cifrar("71654320")).isNotEqualTo(cifrador.cifrar("71654320"));
    }

    @Test
    void rechazaClavesQueNoSonDe32Bytes() {
        assertThatThrownBy(() -> new CifradorAesGcm(Base64.getEncoder().encodeToString("corta".getBytes())))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
