package com.altavista.transferencias.infrastructure;

import com.altavista.transferencias.domain.exception.RipiFalloException;
import com.altavista.transferencias.domain.exception.RipiNoDisponibleException;
import com.altavista.transferencias.domain.model.OrdenRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi;
import com.altavista.transferencias.domain.model.RespuestaRipi.Resultado;
import com.altavista.transferencias.domain.model.TipoDocumento;
import com.altavista.transferencias.infrastructure.adapter.out.ripi.RipiWebClientAdapter;
import com.jayway.jsonpath.JsonPath;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contrato de lo que este servicio espera de RIPI (sección 4.2), contra un servidor HTTP simulado:
 * 201 con el resultado, 409 con el resultado original, 503 en mantenimiento y timeout sin respuesta.
 */
class RipiContratoTest {

    private static final OrdenRipi ORDEN = new OrdenRipi("TRF0123456789ABCDEF1", "1001", "1001-0003-87", "1007",
            "4455-1290-33", TipoDocumento.CC, "1017234567", 500_000);

    private MockWebServer ripi;
    private RipiWebClientAdapter cliente;

    @BeforeEach
    void iniciar() throws Exception {
        ripi = new MockWebServer();
        ripi.start();
        cliente = clienteCon(Duration.ofMillis(500), 10, 5);
    }

    @AfterEach
    void detener() throws Exception {
        ripi.shutdown();
    }

    private RipiWebClientAdapter clienteCon(Duration timeout, int ventana, int minimoLlamadas) {
        CircuitBreaker breaker = CircuitBreaker.of("contrato", CircuitBreakerConfig.custom()
                .slidingWindowSize(ventana).minimumNumberOfCalls(minimoLlamadas).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(1))
                .recordExceptions(RipiFalloException.class, RipiNoDisponibleException.class).build());
        return new RipiWebClientAdapter(WebClient.builder().baseUrl(ripi.url("/").toString()).build(), timeout, breaker);
    }

    private static MockResponse json(int codigo, String cuerpo) {
        return new MockResponse().setResponseCode(codigo).setHeader("Content-Type", "application/json").setBody(cuerpo);
    }

    @Test
    void enviaLaOrdenConLosCamposYElFormatoQueRipiExige() throws Exception {
        ripi.enqueue(json(201, "{\"referencia\":\"TRF0123456789ABCDEF1\",\"estado\":\"ACEPTADA\"}"));

        RespuestaRipi r = cliente.enviar(ORDEN).block();

        RecordedRequest peticion = ripi.takeRequest(1, TimeUnit.SECONDS);
        assertThat(peticion.getMethod()).isEqualTo("POST");
        assertThat(peticion.getPath()).isEqualTo("/ordenes");
        assertThat(peticion.getHeader("Content-Type")).startsWith("application/json");
        String cuerpo = peticion.getBody().readUtf8();
        assertThat((String) JsonPath.read(cuerpo, "$.referencia")).matches("[A-Za-z0-9]{1,20}");
        assertThat((String) JsonPath.read(cuerpo, "$.entidadOrigen")).isEqualTo("1001");
        assertThat((String) JsonPath.read(cuerpo, "$.cuentaOrigen")).isEqualTo("1001-0003-87");
        assertThat((String) JsonPath.read(cuerpo, "$.entidadDestino")).isEqualTo("1007");
        assertThat((String) JsonPath.read(cuerpo, "$.cuentaDestino")).isEqualTo("4455-1290-33");
        assertThat((String) JsonPath.read(cuerpo, "$.tipoDocumento")).isEqualTo("CC");
        assertThat((String) JsonPath.read(cuerpo, "$.documento")).isEqualTo("1017234567");
        assertThat((Integer) JsonPath.read(cuerpo, "$.valor")).isEqualTo(500_000);
        assertThat(r).isEqualTo(new RespuestaRipi("TRF0123456789ABCDEF1", Resultado.ACEPTADA, null));
    }

    @Test
    void interpretaUnaOrdenRechazadaConSuMotivo() {
        ripi.enqueue(json(201, "{\"referencia\":\"TRF0123456789ABCDEF1\",\"estado\":\"RECHAZADA\",\"motivo\":\"CUENTA_INEXISTENTE\"}"));

        RespuestaRipi r = cliente.enviar(ORDEN).block();

        assertThat(r.resultado()).isEqualTo(Resultado.RECHAZADA);
        assertThat(r.motivo()).isEqualTo("CUENTA_INEXISTENTE");
    }

    @Test
    void unaReferenciaRepetidaResponde409ConElResultadoOriginalYSeTrataComoDefinitivo() {
        ripi.enqueue(json(409, "{\"referencia\":\"TRF0123456789ABCDEF1\",\"estado\":\"ACEPTADA\"}"));

        assertThat(cliente.enviar(ORDEN).block().resultado()).isEqualTo(Resultado.ACEPTADA);
    }

    @Test
    void laVentanaDeMantenimientoSeReportaComoNoDisponible() {
        ripi.enqueue(new MockResponse().setResponseCode(503));

        assertThatThrownBy(() -> cliente.enviar(ORDEN).block()).isInstanceOf(RipiNoDisponibleException.class);
    }

    @Test
    void sinRespuestaAntesDelTimeoutFallaConResultadoDesconocido() {
        ripi.enqueue(json(201, "{\"referencia\":\"TRF0123456789ABCDEF1\",\"estado\":\"ACEPTADA\"}")
                .setHeadersDelay(3, TimeUnit.SECONDS));

        assertThatThrownBy(() -> cliente.enviar(ORDEN).block()).isInstanceOf(RipiFalloException.class);
    }

    @Test
    void unaRespuestaInesperadaSeTrataComoFalloYNoComoRechazo() {
        ripi.enqueue(new MockResponse().setResponseCode(500));
        ripi.enqueue(json(201, "{\"referencia\":\"X\",\"estado\":\"OTRO\"}"));

        assertThatThrownBy(() -> cliente.enviar(ORDEN).block()).isInstanceOf(RipiFalloException.class);
        assertThatThrownBy(() -> cliente.enviar(ORDEN).block()).isInstanceOf(RipiFalloException.class);
    }

    @Test
    void conRipiCaidoElCircuitoSeAbreYDejaDeLlamarlo() {
        for (int i = 0; i < 5; i++) {
            ripi.enqueue(new MockResponse().setResponseCode(500));
        }
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> cliente.enviar(ORDEN).block()).isInstanceOf(RipiFalloException.class);
        }
        int llamadas = ripi.getRequestCount();

        assertThatThrownBy(() -> cliente.enviar(ORDEN).block()).isInstanceOf(RipiNoDisponibleException.class);
        assertThat(ripi.getRequestCount()).isEqualTo(llamadas);
    }
}
