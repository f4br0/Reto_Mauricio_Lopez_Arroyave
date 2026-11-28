package com.altavista.transferencias.infrastructure;

import com.altavista.transferencias.application.port.in.TransferirUseCase;
import com.altavista.transferencias.application.port.in.TransferirUseCase.ComandoTransferir;
import com.altavista.transferencias.domain.model.EstadoTransferencia;
import com.altavista.transferencias.domain.model.TipoDocumento;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.connection.init.ResourceDatabasePopulator;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.ripi.despachador.habilitado=false")
@AutoConfigureWebTestClient
class TransferenciasApiIntegrationTest {

    @Autowired WebTestClient web;
    @Autowired DatabaseClient db;
    @Autowired ConnectionFactory connectionFactory;
    @Autowired TransferirUseCase transferir;
    @Value("${app.jwt.secret}") String secreto;

    @BeforeEach
    void recargarDatosIniciales() {
        db.sql("delete from orden_ripi").fetch().rowsUpdated().block();
        db.sql("delete from transferencia").fetch().rowsUpdated().block();
        db.sql("delete from movimiento").fetch().rowsUpdated().block();
        db.sql("delete from cuenta").fetch().rowsUpdated().block();
        new ResourceDatabasePopulator(new ClassPathResource("data.sql")).populate(connectionFactory).block();
    }

    private String token(String cliente, String secretoFirma, long expiraEnMs) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(cliente)
                .expirationTime(new Date(System.currentTimeMillis() + expiraEnMs)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secretoFirma.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    private String token(String cliente) throws Exception {
        return token(cliente, secreto, 3_600_000);
    }

    private static String cuerpo(String origen, String entidad, String destino, String doc, Object valor) {
        return """
                {"cuentaOrigen":"%s","entidadDestino":"%s","cuentaDestino":"%s",
                 "tipoDocumentoDestino":"CC","documentoDestino":"%s","valor":%s}""".formatted(origen, entidad, destino, doc, valor);
    }

    private EntityExchangeResult<String> post(String token, String key, String cuerpo) {
        WebTestClient.RequestBodySpec peticion = web.post().uri("/v1/transferencias")
                .header("Authorization", token).contentType(MediaType.APPLICATION_JSON);
        if (key != null) {
            peticion.header("Idempotency-Key", key);
        }
        return peticion.bodyValue(cuerpo).exchange().expectBody(String.class).returnResult();
    }

    private EntityExchangeResult<String> movimientos(String token, String cuenta, String desde, String hasta,
                                                     String limite, String cursor) {
        return web.get().uri(b -> {
                    b.path("/v1/cuentas/{c}/movimientos").queryParam("desde", desde).queryParam("hasta", hasta);
                    if (limite != null) {
                        b.queryParam("limite", limite);
                    }
                    if (cursor != null) {
                        b.queryParam("cursor", cursor);
                    }
                    return b.build(cuenta);
                })
                .headers(h -> {
                    if (token != null) {
                        h.set("Authorization", token);
                    }
                })
                .exchange().expectBody(String.class).returnResult();
    }

    private long saldo(String cuenta) {
        return db.sql("select saldo from cuenta where numero = :n").bind("n", cuenta)
                .map(r -> r.get("saldo", Long.class)).one().block();
    }

    private long contar(String tabla) {
        return db.sql("select count(*) as n from " + tabla).map(r -> r.get("n", Long.class)).one().block();
    }

    @Test
    void cargaInicialTiene6CuentasY14Movimientos() {
        assertThat(contar("cuenta")).isEqualTo(6);
        assertThat(contar("movimiento")).isEqualTo(14);
    }

    @Test
    void s1_trasladoInternoRespondeCreatedSinGmf() throws Exception {
        web.post().uri("/v1/transferencias").header("Authorization", token("C-501"))
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 1000000))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().exists("Location")
                .expectBody()
                .jsonPath("$.estado").isEqualTo("APLICADA")
                .jsonPath("$.gmf").isEqualTo(0)
                .jsonPath("$.debitoTotal").isEqualTo(1000000)
                .jsonPath("$.codigoRechazo").doesNotExist();
        assertThat(saldo("1001-0001-23")).isEqualTo(1_450_000);
        assertThat(saldo("1001-0002-41")).isEqualTo(16_800_000);
    }

    @Test
    void s2_externaRespondeAcceptedEnProcesoConGmfDelExcedente() throws Exception {
        web.post().uri("/v1/transferencias").header("Authorization", token("C-502"))
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(cuerpo("1001-0003-87", "1007", "4455-1290-33", "1017234567", 500000))
                .exchange()
                .expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.estado").isEqualTo("EN_PROCESO")
                .jsonPath("$.gmf").isEqualTo(1076)
                .jsonPath("$.debitoTotal").isEqualTo(501076);
        assertThat(saldo("1001-0003-87")).isEqualTo(18_398_924);
    }

    @Test
    void s3_saldoInsuficienteRespondeUnprocessableYNoMuevePlata() throws Exception {
        web.post().uri("/v1/transferencias").header("Authorization", token("C-501"))
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .bodyValue(cuerpo("1001-0002-41", "1001", "1001-0003-87", "43871266", 15800000))
                .exchange()
                .expectStatus().isEqualTo(422)
                .expectBody()
                .jsonPath("$.estado").isEqualTo("RECHAZADA")
                .jsonPath("$.codigoRechazo").isEqualTo("SALDO_INSUFICIENTE")
                .jsonPath("$.gmf").isEqualTo(63200);
        assertThat(saldo("1001-0002-41")).isEqualTo(15_800_000);
    }

    @Test
    void consultaLaTransferenciaYElExtractoConFechaEnHoraDeColombiaConMilisegundos() throws Exception {
        String id = JsonPath.read(post(token("C-501"), UUID.randomUUID().toString(),
                cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 1000000)).getResponseBody(), "$.id");

        web.get().uri("/v1/transferencias/" + id).header("Authorization", token("C-501")).exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.estado").isEqualTo("APLICADA");
        web.get().uri("/v1/transferencias/" + id).header("Authorization", token("C-502")).exchange()
                .expectStatus().isForbidden();
        web.get().uri("/v1/transferencias/" + UUID.randomUUID()).header("Authorization", token("C-501")).exchange()
                .expectStatus().isNotFound();

        web.get().uri("/v1/cuentas/1001-0001-23/movimientos?desde=2026-11-01&hasta=2026-11-30")
                .header("Authorization", token("C-501")).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(1)
                .jsonPath("$[0].fechaHora").isEqualTo("2026-11-02T08:14:00.000-05:00")
                .jsonPath("$[0].tipo").isEqualTo("CREDITO")
                .jsonPath("$[0].concepto").isEqualTo("ABONO_NOMINA")
                .jsonPath("$[0].valor").isEqualTo(4200000)
                .jsonPath("$[0].referencia").isEqualTo("NOM-77120")
                .jsonPath("$.length()").isEqualTo(4);
    }

    @Test
    void extractoPaginaPorCursorEnEncabezado() throws Exception {
        String token = token("C-504");
        EntityExchangeResult<String> primera = movimientos(token, "1001-0005-62", "2026-11-18", "2026-11-19", "3", null);
        assertThat(primera.getStatus().value()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(primera.getResponseBody(), "$.length()")).isEqualTo(3);
        String cursor = primera.getResponseHeaders().getFirst("X-Siguiente-Cursor");
        assertThat(cursor).isNotBlank();

        EntityExchangeResult<String> segunda = movimientos(token, "1001-0005-62", "2026-11-18", "2026-11-19", "3", cursor);
        assertThat(segunda.getStatus().value()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(segunda.getResponseBody(), "$[0].id")).isEqualTo(13);
        assertThat((Integer) JsonPath.read(segunda.getResponseBody(), "$.length()")).isEqualTo(1);
        assertThat(segunda.getResponseHeaders().containsKey("X-Siguiente-Cursor")).isFalse();
    }

    @Test
    void sinTokenOConTokenInvalidoRespondeUnauthorized() throws Exception {
        assertThat(movimientos(null, "1001-0001-23", "2026-11-01", "2026-11-30", null, null).getStatus().value())
                .isEqualTo(401);
        assertThat(movimientos(token("C-501", "otro-secreto-de-al-menos-32-bytes-0000", 3_600_000),
                "1001-0001-23", "2026-11-01", "2026-11-30", null, null).getStatus().value()).isEqualTo(401);
        assertThat(movimientos(token("C-501", secreto, -60_000),
                "1001-0001-23", "2026-11-01", "2026-11-30", null, null).getStatus().value()).isEqualTo(401);
    }

    @Test
    void cuentaAjenaRespondeForbiddenSinFiltrarElNumeroCompleto() throws Exception {
        EntityExchangeResult<String> r = movimientos(token("C-502"), "1001-0001-23", "2026-11-01", "2026-11-30", null, null);
        assertThat(r.getStatus().value()).isEqualTo(403);
        assertThat(r.getResponseBody()).contains("****").doesNotContain("1001-0001-23");

        EntityExchangeResult<String> t = post(token("C-502"), UUID.randomUUID().toString(),
                cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 1000));
        assertThat(t.getStatus().value()).isEqualTo(403);
        assertThat(t.getResponseBody()).doesNotContain("1001-0001-23").doesNotContain("71654320");
        assertThat(saldo("1001-0001-23")).isEqualTo(2_450_000);
    }

    @Test
    void solicitudesMalformadasRespondenBadRequestSinEcoDeLosDatos() throws Exception {
        String token = token("C-501");
        assertThat(post(token, "no-es-uuid", cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 1000))
                .getStatus().value()).isEqualTo(400);
        assertThat(post(token, null, cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 1000))
                .getStatus().value()).isEqualTo(400);
        EntityExchangeResult<String> decimal = post(token, UUID.randomUUID().toString(),
                cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", "1000.5"));
        assertThat(decimal.getStatus().value()).isEqualTo(400);
        assertThat(decimal.getResponseBody()).doesNotContain("71654320");
        assertThat(post(token, UUID.randomUUID().toString(), cuerpo("1001-0001-23", "10", "x", "71654320", 1000))
                .getStatus().value()).isEqualTo(400);
    }

    @Test
    void repetirLaSolicitudDevuelveElMismoResultadoYUnaIdempotencyKeyConOtroCuerpoEs409() throws Exception {
        String key = UUID.randomUUID().toString();
        String token = token("C-501");
        String cuerpo = cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 1000000);

        EntityExchangeResult<String> primera = post(token, key, cuerpo);
        EntityExchangeResult<String> segunda = post(token, key, cuerpo);

        assertThat(primera.getStatus().value()).isEqualTo(201);
        assertThat(segunda.getStatus().value()).isEqualTo(201);
        assertThat(segunda.getResponseHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(segunda.getResponseBody()).isEqualTo(primera.getResponseBody());
        assertThat(contar("transferencia")).isEqualTo(1);
        assertThat(saldo("1001-0001-23")).isEqualTo(1_450_000);

        EntityExchangeResult<String> conflicto = post(token, key,
                cuerpo("1001-0001-23", "1001", "1001-0002-41", "71654320", 2000000));
        assertThat(conflicto.getStatus().value()).isEqualTo(409);
        assertThat(conflicto.getResponseHeaders().getContentType().toString()).contains("application/problem+json");
    }

    @Test
    void elDocumentoDelBeneficiarioSeGuardaCifrado() throws Exception {
        post(token("C-502"), UUID.randomUUID().toString(),
                cuerpo("1001-0003-87", "1007", "4455-1290-33", "1017234567", 500000));
        String guardado = db.sql("select documento_cifrado from transferencia")
                .map(r -> r.get("documento_cifrado", String.class)).one().block();
        assertThat(guardado).isNotBlank().doesNotContain("1017234567");
    }

    @Test
    void transferenciasConcurrentesNuncaDejanElSaldoNegativoNiSeDuplican() throws Exception {
        // 10 canales a la vez, 300.000 cada uno, saldo 2.450.000: caben 8
        List<Callable<EstadoTransferencia>> tareas = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tareas.add(() -> transferir.transferir(new ComandoTransferir("C-501", UUID.randomUUID(), "1001-0001-23",
                    "1001", "1001-0002-41", TipoDocumento.CC, "71654320", 300_000))
                    .block().transferencia().estado());
        }
        List<EstadoTransferencia> estados = ejecutarEnParalelo(tareas);

        assertThat(estados).filteredOn(e -> e == EstadoTransferencia.APLICADA).hasSize(8);
        assertThat(estados).filteredOn(e -> e == EstadoTransferencia.RECHAZADA).hasSize(2);
        assertThat(saldo("1001-0001-23")).isEqualTo(50_000);
        assertThat(saldo("1001-0002-41")).isEqualTo(15_800_000 + 2_400_000);
    }

    @Test
    void reintentoSimultaneoConLaMismaIdempotencyKeyCreaUnaSolaTransferencia() throws Exception {
        UUID key = UUID.randomUUID();
        List<Callable<UUID>> tareas = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tareas.add(() -> transferir.transferir(new ComandoTransferir("C-501", key, "1001-0001-23", "1001",
                    "1001-0002-41", TipoDocumento.CC, "71654320", 1_000_000)).block().transferencia().id());
        }
        List<UUID> ids = ejecutarEnParalelo(tareas);

        assertThat(ids).containsOnly(ids.get(0));
        assertThat(contar("transferencia")).isEqualTo(1);
        assertThat(saldo("1001-0001-23")).isEqualTo(1_450_000);
    }

    @Test
    void transferenciasCruzadasAB_BAnoGeneranDeadlockNiPierdenDinero() throws Exception {
        long totalAntes = saldo("1001-0001-23") + saldo("1001-0002-41");
        List<Callable<EstadoTransferencia>> tareas = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tareas.add(() -> transferir.transferir(new ComandoTransferir("C-501", UUID.randomUUID(), "1001-0001-23",
                    "1001", "1001-0002-41", TipoDocumento.CC, "71654320", 10_000)).block().transferencia().estado());
            tareas.add(() -> transferir.transferir(new ComandoTransferir("C-501", UUID.randomUUID(), "1001-0002-41",
                    "1001", "1001-0001-23", TipoDocumento.CC, "71654320", 10_000)).block().transferencia().estado());
        }
        List<EstadoTransferencia> estados = ejecutarEnParalelo(tareas);

        assertThat(estados).containsOnly(EstadoTransferencia.APLICADA);
        assertThat(saldo("1001-0001-23") + saldo("1001-0002-41")).isEqualTo(totalAntes);
    }

    private static <T> List<T> ejecutarEnParalelo(List<Callable<T>> tareas) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tareas.size());
        try {
            List<T> resultados = new ArrayList<>();
            for (Future<T> f : pool.invokeAll(tareas)) {
                resultados.add(f.get());
            }
            return resultados;
        } finally {
            pool.shutdownNow();
        }
    }
}
