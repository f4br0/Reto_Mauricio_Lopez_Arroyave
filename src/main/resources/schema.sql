CREATE SEQUENCE IF NOT EXISTS movimiento_seq START WITH 100 INCREMENT BY 1;

CREATE TABLE cuenta (
    numero                VARCHAR(20) PRIMARY KEY,
    cliente               VARCHAR(20) NOT NULL,
    tipo                  VARCHAR(20) NOT NULL,
    estado                VARCHAR(20) NOT NULL,
    saldo                 BIGINT      NOT NULL,
    exenta_gmf            BOOLEAN     NOT NULL,
    debitos_gravables_mes BIGINT      NOT NULL
);

CREATE TABLE movimiento (
    id         BIGINT PRIMARY KEY,
    cuenta     VARCHAR(20)  NOT NULL,
    fecha_hora TIMESTAMP(3) WITH TIME ZONE NOT NULL,
    tipo       VARCHAR(10)  NOT NULL,
    concepto   VARCHAR(20)  NOT NULL,
    valor      BIGINT       NOT NULL,
    referencia VARCHAR(20)  NOT NULL
);
-- Sostiene el extracto por keyset sin examinar filas de otras cuentas.
CREATE INDEX idx_mov_cuenta_fecha_id ON movimiento (cuenta, fecha_hora, id);

CREATE TABLE transferencia (
    id                UUID PRIMARY KEY,
    referencia        VARCHAR(20)  NOT NULL,
    idempotency_key   UUID         NOT NULL UNIQUE,
    cliente           VARCHAR(20)  NOT NULL,
    cuenta_origen     VARCHAR(20)  NOT NULL,
    entidad_destino   VARCHAR(4)   NOT NULL,
    cuenta_destino    VARCHAR(30)  NOT NULL,
    tipo_documento    VARCHAR(3)   NOT NULL,
    documento_cifrado VARCHAR(200) NOT NULL,
    valor             BIGINT       NOT NULL,
    gmf               BIGINT       NOT NULL,
    debito_total      BIGINT       NOT NULL,
    estado            VARCHAR(20)  NOT NULL,
    codigo_rechazo    VARCHAR(30),
    fecha_hora        TIMESTAMP(3) WITH TIME ZONE NOT NULL
);

CREATE TABLE orden_ripi (
    transferencia_id UUID PRIMARY KEY,
    estado           VARCHAR(10) NOT NULL,
    intentos         INT         NOT NULL,
    proximo_intento  TIMESTAMP(3) WITH TIME ZONE NOT NULL
);
-- El despachador solo busca pendientes vencidas.
CREATE INDEX idx_orden_estado_proximo ON orden_ripi (estado, proximo_intento);
