package com.dev.RCA.helper;

import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Instant;

@Service
public class PrometheusClient {

    private final WebClient prometheusWebClient;

    public PrometheusClient(WebClient prometheusWebClient) {
        this.prometheusWebClient = prometheusWebClient;
    }

    public Mono<String> instantQuery(String promQl) {
        return instantQuery(promQl, null);
    }

    public Mono<String> instantQuery(String promQl, Instant evaluationTime) {
        if (evaluationTime != null) {
            return prometheusWebClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/query")
                            .queryParam("query", "{promQl}")
                            .queryParam("time", "{time}")
                            .build(promQl, evaluationTime.getEpochSecond()))
                    .retrieve()
                    .bodyToMono(String.class);
        }

        return prometheusWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/query")
                        .queryParam("query", "{promQl}")
                        .build(promQl))
                .retrieve()
                .bodyToMono(String.class);
    }
}
