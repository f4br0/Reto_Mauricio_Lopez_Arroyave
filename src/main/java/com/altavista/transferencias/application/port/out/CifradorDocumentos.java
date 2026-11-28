package com.altavista.transferencias.application.port.out;

public interface CifradorDocumentos {

    String cifrar(String textoPlano);

    String descifrar(String textoCifrado);
}
