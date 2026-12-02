package io.quarkus.qe;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.TimeUnit;

import org.apache.http.HttpStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.quarkus.test.bootstrap.JaegerService;
import io.quarkus.test.bootstrap.RestService;
import io.quarkus.test.scenarios.QuarkusScenario;
import io.quarkus.test.services.JaegerContainer;
import io.quarkus.test.services.QuarkusApplication;
import io.restassured.response.Response;

@QuarkusScenario
public class ClientResourceIT {

    private static final String SERVICE_NAME = "test-traced-service";
    private static final String CLIENT_ENDPOINT = "/client";
    private static final String OPERATION = "GET " + CLIENT_ENDPOINT;

    @JaegerContainer()
    static final JaegerService jaeger = new JaegerService();

    @QuarkusApplication
    static final RestService app = new RestService()
            .withProperty("quarkus.otel.exporter.otlp.endpoint", jaeger::getCollectorUrl);

    @Test
    public void shouldUpdateJaegerAsTracer() {
        app.given()
                .get(CLIENT_ENDPOINT)
                .then()
                .statusCode(HttpStatus.SC_OK)
                .body(equalTo("I'm a client"));

        // Jaeger v3 API requires a time window (v1 API did not)
        String startMin = Instant.now().minus(1, ChronoUnit.HOURS).toString();
        String startMax = Instant.now().plus(1, ChronoUnit.HOURS).toString();

        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> given()
                .queryParam("query.service_name", SERVICE_NAME)
                .queryParam("query.operation_name", OPERATION)
                .queryParam("query.start_time_min", startMin)
                .queryParam("query.start_time_max", startMax)
                .get(jaeger.getTraceV3Url())
                .then()
                .statusCode(HttpStatus.SC_OK)
                .body("result.resourceSpans", hasSize(1))
                .body("result.resourceSpans[0].scopeSpans[0].spans", hasSize(1))
                .body("result.resourceSpans[0].scopeSpans[0].spans[0].name", equalTo(OPERATION))
                .body("result.resourceSpans[0].scopeSpans[0].spans[0].events.name",
                        hasItems("ClientResource called")));

        Response response = given()
                .queryParam("service", SERVICE_NAME)
                .get(jaeger.getOperationsUrl());
        Assertions.assertEquals(HttpStatus.SC_OK, response.getStatusCode());
        Assertions.assertEquals(OPERATION, response.body().jsonPath().getString("operations[0].name"));
        Assertions.assertEquals("server", response.body().jsonPath().getString("operations[0].spanKind"));
    }

}
