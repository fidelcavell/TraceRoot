package com.dev.RCA.helper;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrometheusClientTest {

    @Test
    void encodesPromQlWithCurlyBracesWithoutTemplateExpansionError() {
        AtomicReference<URI> capturedUri = new AtomicReference<>();
        ExchangeFunction stubExchange = (ClientRequest request) -> {
            capturedUri.set(request.url());
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .body("{\"status\":\"success\",\"data\":{\"result\":[]}}")
                    .build());
        };

        WebClient webClient = WebClient.builder()
                .baseUrl("http://localhost:9090/api/v1")
                .exchangeFunction(stubExchange)
                .build();

        PrometheusClient client = new PrometheusClient(webClient);
        String promQl = "100 - (avg(rate(node_cpu_seconds_total{job=\"node-exporter\",mode=\"idle\"}[1m])) * 100)";

        String body = client.instantQuery(promQl).block();

        assertNotNull(body);
        URI uri = capturedUri.get();
        assertNotNull(uri);
        assertEquals("/api/v1/query", uri.getPath());
        String decodedQuery = URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8);
        assertEquals("query=" + promQl, decodedQuery);
    }

    @Test
    void appendsUnixEpochTimeWhenEvaluationTimeProvided() {
        AtomicReference<URI> capturedUri = new AtomicReference<>();
        ExchangeFunction stubExchange = (ClientRequest request) -> {
            capturedUri.set(request.url());
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .body("{\"status\":\"success\",\"data\":{\"result\":[]}}")
                    .build());
        };

        WebClient webClient = WebClient.builder()
                .baseUrl("http://localhost:9090/api/v1")
                .exchangeFunction(stubExchange)
                .build();

        PrometheusClient client = new PrometheusClient(webClient);
        Instant evalTime = Instant.ofEpochSecond(1764700000L);

        client.instantQuery("up{job=\"spring-boot\"}", evalTime).block();

        URI uri = capturedUri.get();
        assertNotNull(uri);
        assertTrue(uri.getRawQuery().contains("time=1764700000"));
    }
}
