package com.altavista.transferencias.infrastructure;

import com.altavista.transferencias.application.port.in.DespacharOrdenesUseCase;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.r2dbc.spi.ConnectionFactory;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** S2 de punta a punta contra RIPI simulado: envío, reverso, timeout con reenvío e idempotencia. */
@SpringBootTest(properties = {
        "spring.r2dbc.url=r2dbc:h2:mem:///ripi?options=DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000",
        "app.ripi.despachador.habilitado=false",
        "app.ripi.despachador.backoff-base=1ms",
        "app.ripi.timeout=500ms"})
@AutoConfigureWebTestClient
class RipiIntegracionTest {

    private static final String ORIGEN = "1001-0003-87";
    private static final MockWebServer RIPI = iniciarRipi();

    private static MockWebServer iniciarRipi() {
        try {
            MockWebServer servidor = new MockWebServer();
            servidor.start();
            return servidor;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.ripi.base-url", () -> RIPI.url("/").toString());
    }

    @AfterAll
    static void detenerRipi() throws Exception {
        RIPI.shutdown();
    }

    @Autowired WebTestClient web;
    @Autowired DatabaseClient db;
    @Autowired ConnectionFactory connectionFactory;
    @Autowired DespacharOrdenesUseCase despachador;
    @Value("${app.jwt.secret}") String secreto;

    @BeforeEach
    void recargarDatosIniciales() {
        for (String tabla : new String[]{"orden_ripi", "transferencia", "movimiento", "cuenta"}) {
            db.sql("delete from " + tabla).fetch().rowsUpdated().block();
        }
        new ResourceDatabasePopulator(new ClassPathResource("data.sql")).populate(connectionFactory).block();
    }

    private String token() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject("C-502")
                .expirationTime(new Date(System.currentTimeMillis() + 3_600_000)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secreto.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    private String solicitarS2(String llave) throws Exception {
        return web.post().uri("/v1/transferencias").header("Authorization", token())
                .header("Idempotency-Key", llave).contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"cuentaOrigen":"1001-0003-87","entidadDestino":"1007","cuentaDestino":"4455-1290-33",
                         "tipoDocumentoDestino":"CC","documentoDestino":"1017234567","valor":500000}""")
                .exchange().expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.estado").isEqualTo("EN_PROCESO")
                .returnResult().getResponseHeaders().getLocation().getPath();
    }

    private void estadoEs(String ubicacion, String estado) throws Exception {
        web.get().uri(ubicacion).header("Authorization", token()).exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.estado").isEqualTo(estado);
    }

    private long saldo() {
        return db.sql("select saldo from cuenta where numero = :n").bind("n", ORIGEN)
                .map(r -> r.get("saldo", Long.class)).one().block();
    }

    private static MockResponse respuesta(int codigo, String estado) {
        return new MockResponse().setResponseCode(codigo).setHeader("Content-Type", "application/json")
                .setBody("{\"referencia\":\"X\",\"estado\":\"" + estado + "\"}");
    }

    @Test
    void ordenAceptadaPasaAAplicadaYUnaSolicitudRepetidaNoGeneraOtraOrden() throws Exception {
        int antes = RIPI.getRequestCount();
        RIPI.enqueue(respuesta(201, "ACEPTADA"));
        String llave = UUID.randomUUID().toString();

        String ubicacion = solicitarS2(llave);
        solicitarS2(llave);
        assertThat(despachador.despachar().block()).isEqualTo(1);
        assertThat(despachador.despachar().block()).isZero();

        RecordedRequest recibida = RIPI.takeRequest(1, TimeUnit.SECONDS);
        assertThat(recibida.getPath()).isEqualTo("/ordenes");
        assertThat(RIPI.getRequestCount() - antes).isEqualTo(1);
        estadoEs(ubicacion, "APLICADA");
        assertThat(saldo()).isEqualTo(18_398_924);
    }

    @Test
    void ordenRechazadaReversaElDebitoTotalYQuedaReversada() throws Exception {
        RIPI.enqueue(respuesta(201, "RECHAZADA"));

        String ubicacion = solicitarS2(UUID.randomUUID().toString());
        assertThat(saldo()).isEqualTo(18_398_924);
        despachador.despachar().block();

        estadoEs(ubicacion, "REVERSADA");
        assertThat(saldo()).isEqualTo(18_900_000);
        long reversos = db.sql("select count(*) as n from movimiento where cuenta = :c and concepto = 'REVERSO'")
                .bind("c", ORIGEN).map(r -> r.get("n", Long.class)).one().block();
        assertThat(reversos).isEqualTo(2);
    }

    @Test
    void siRipiNoRespondeSeReenviaConLaMismaReferenciaYSeAceptaElResultadoOriginal() throws Exception {
        int antes = RIPI.getRequestCount();
        RIPI.enqueue(respuesta(201, "ACEPTADA").setHeadersDelay(3, TimeUnit.SECONDS));
        RIPI.enqueue(respuesta(409, "ACEPTADA"));

        String ubicacion = solicitarS2(UUID.randomUUID().toString());
        despachador.despachar().block();
        estadoEs(ubicacion, "EN_PROCESO");
        assertThat(saldo()).isEqualTo(18_398_924);

        Thread.sleep(50);
        despachador.despachar().block();

        estadoEs(ubicacion, "APLICADA");
        assertThat(RIPI.getRequestCount() - antes).isEqualTo(2);
        String primera = RIPI.takeRequest(1, TimeUnit.SECONDS).getBody().readUtf8();
        String segunda = RIPI.takeRequest(1, TimeUnit.SECONDS).getBody().readUtf8();
        assertThat(segunda).isEqualTo(primera);
    }
}
