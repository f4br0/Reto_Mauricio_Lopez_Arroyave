package com.altavista.transferencias.infrastructure.adapter.out.crypto;

import com.altavista.transferencias.application.port.out.CifradorDocumentos;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import static com.altavista.transferencias.domain.Constantes.Cifrado.ALGORITMO_CLAVE;
import static com.altavista.transferencias.domain.Constantes.Cifrado.IV_BYTES;
import static com.altavista.transferencias.domain.Constantes.Cifrado.LONGITUD_CLAVE_BYTES;
import static com.altavista.transferencias.domain.Constantes.Cifrado.TAG_BITS;
import static com.altavista.transferencias.domain.Constantes.Cifrado.TRANSFORMACION;

/** AES-256-GCM con IV aleatorio por valor; el IV viaja antepuesto al texto cifrado. */
public class CifradorAesGcm implements CifradorDocumentos {

    private final SecretKeySpec clave;
    private final SecureRandom azar = new SecureRandom();

    public CifradorAesGcm(String claveBase64) {
        byte[] bytes = Base64.getDecoder().decode(claveBase64);
        if (bytes.length != LONGITUD_CLAVE_BYTES) {
            throw new IllegalArgumentException("DOCUMENT_ENCRYPTION_KEY debe ser una clave de 32 bytes en Base64");
        }
        this.clave = new SecretKeySpec(bytes, ALGORITMO_CLAVE);
    }

    @Override
    public String cifrar(String textoPlano) {
        try {
            byte[] iv = new byte[IV_BYTES];
            azar.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMACION);
            cipher.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cifrado = cipher.doFinal(textoPlano.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar el documento", e);
        }
    }

    @Override
    public String descifrar(String textoCifrado) {
        try {
            byte[] datos = Base64.getDecoder().decode(textoCifrado);
            Cipher cipher = Cipher.getInstance(TRANSFORMACION);
            cipher.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(TAG_BITS, datos, 0, IV_BYTES));
            return new String(cipher.doFinal(datos, IV_BYTES, datos.length - IV_BYTES), java.nio.charset.StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo descifrar el documento", e);
        }
    }
}
