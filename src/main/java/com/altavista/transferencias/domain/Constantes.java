package com.altavista.transferencias.domain;

import java.net.URI;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Punto único de constantes de la aplicación, agrupadas por responsabilidad. */
public final class Constantes {

    private Constantes() {
    }

    /** Reglas de negocio de las transferencias. */
    public static final class Transferencia {
        public static final String ENTIDAD_COOPERATIVA = "1001";
        public static final long VALOR_MINIMO = 1;
        public static final long VALOR_MAXIMO = 20_000_000;
        public static final String PREFIJO_REFERENCIA = "TRF";
        public static final int LONGITUD_SUFIJO_REFERENCIA = 17;

        private Transferencia() {
        }
    }

    /** Impuesto GMF (4x1000) y su exención. */
    public static final class Gmf {
        public static final long UVT_2026 = 52_374L;
        public static final long UVT_TOPE_EXENTO_MES = 350;
        public static final long TOPE_EXENTO_MES = UVT_TOPE_EXENTO_MES * UVT_2026;
        public static final long TARIFA_POR_MIL = 4L;
        public static final long DIVISOR_MIL = 1000L;
        public static final long MITAD_DIVISOR_MIL = 500L;

        private Gmf() {
        }
    }

    /** Fechas y zonas horarias. */
    public static final class Tiempo {
        public static final ZoneId COLOMBIA = ZoneId.of("America/Bogota");
        public static final DateTimeFormatter FORMATO_FECHA_HORA =
                DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

        private Tiempo() {
        }
    }

    /** Contrato HTTP. */
    public static final class Web {
        public static final String HEADER_SIGUIENTE_CURSOR = "X-Siguiente-Cursor";
        public static final String HEADER_REPETIDA = "Idempotent-Replayed";
        public static final URI SIN_INSTANCIA = URI.create("about:blank");

        private Web() {
        }
    }

    /** Reintentos ante conflictos transitorios de base de datos. */
    public static final class Reintentos {
        public static final int MAXIMO = 4;
        public static final Duration ESPERA_INICIAL = Duration.ofMillis(10);
        public static final Duration ESPERA_MAXIMA = Duration.ofMillis(100);

        private Reintentos() {
        }
    }

    /** Contrato con RIPI. */
    public static final class Ripi {
        public static final String PATH_ORDENES = "/ordenes";

        private Ripi() {
        }
    }

    /** Cifrado AES-GCM de documentos. */
    public static final class Cifrado {
        public static final String ALGORITMO_CLAVE = "AES";
        public static final String TRANSFORMACION = "AES/GCM/NoPadding";
        public static final int LONGITUD_CLAVE_BYTES = 32;
        public static final int IV_BYTES = 12;
        public static final int TAG_BITS = 128;

        private Cifrado() {
        }
    }
}
