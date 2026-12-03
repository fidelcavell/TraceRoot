package com.dev.RCA.service;

import com.dev.RCA.helper.PrometheusClient;
import com.dev.RCA.helper.PrometheusMetricParser;
import com.dev.RCA.model.SystemMetric;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricServiceTest {

    @Test
    void collectsHostAndSpringBootMetricsWithProperTargetQueries() {
        List<String> executedQueries = new ArrayList<>();
        PrometheusClient stubClient = new PrometheusClient(null) {
            @Override
            public Mono<String> instantQuery(String promQl, Instant evaluationTime) {
                executedQueries.add(promQl);
                if (promQl.contains("node_cpu_seconds_total")) {
                    return Mono.just(vectorResponse("23.5"));
                }
                if (promQl.contains("node_memory_MemAvailable_bytes")) {
                    return Mono.just(vectorResponse("6.4"));
                }
                if (promQl.contains("node_network_transmit_bytes_total")) {
                    return Mono.just(vectorResponse("128.2"));
                }
                if (promQl.contains("node_disk_read_time_seconds_total")) {
                    return Mono.just(labeledVectorResponse("device", "vda", "2.4"));
                }
                if (promQl.contains("node_disk_write_time_seconds_total")) {
                    return Mono.just(labeledVectorResponse("device", "vda", "4.1"));
                }
                if (promQl.contains("process_cpu_usage")) {
                    return Mono.just(vectorResponse("12.3"));
                }
                if (promQl.contains("jvm_memory_max_bytes")) {
                    return Mono.just(vectorResponse("48.7"));
                }
                if (promQl.contains("jvm_memory_used_bytes")) {
                    return Mono.just(vectorResponse("249.5"));
                }
                if (promQl.contains("jvm_threads_live_threads")) {
                    return Mono.just(vectorResponse("34"));
                }
                if (promQl.contains("http_server_requests_seconds_count")) {
                    return Mono.just(vectorResponse("0"));
                }
                return Mono.just("{\"status\":\"success\",\"data\":{\"result\":[]}}");
            }
        };

        MetricService metricService = new MetricService(
                stubClient,
                new PrometheusMetricParser(),
                "node-exporter",
                "spring-boot"
        );

        SystemMetric metrics = metricService.collectSystemMetrics();

        assertEquals(23.5, metrics.getCpuTotalUsageInPercent(), 0.001);
        assertEquals(6.4, metrics.getMemoryAvailableInGB(), 0.001);
        assertEquals(128.2, metrics.getNetworkTransmitterInKBps(), 0.001);
        assertEquals(2.4, metrics.getDiskReadLatencyInMs().get("vda"), 0.001);
        assertEquals(4.1, metrics.getDiskWriteLatencyInMs().get("vda"), 0.001);
        assertEquals(12.3, metrics.getAppProcessCpuUsageInPercent(), 0.001);
        assertEquals(48.7, metrics.getJvmHeapUsageInPercent(), 0.001);
        assertEquals(249.5, metrics.getJvmHeapUsedInMB(), 0.001);
        assertEquals(34.0, metrics.getJvmLiveThreads(), 0.001);
        assertEquals(0.0, metrics.getHttpServer5xxPerSec(), 0.001);

        assertTrue(executedQueries.stream().anyMatch(q -> q.contains("mode=\"idle\"") && q.contains("job=\"node-exporter\"")));
        assertTrue(executedQueries.stream().anyMatch(q -> q.contains("device!=\"lo\"") && q.contains("job=\"node-exporter\"")));
        assertTrue(executedQueries.stream().anyMatch(q -> q.contains("job=\"spring-boot\"") && q.contains("area=\"heap\"")));
    }

    @Test
    void usesHistoricalWindowAndEvaluationTimeForTimeFrameMetrics() {
        List<String> executedQueries = new ArrayList<>();
        List<Instant> capturedTimes = new ArrayList<>();
        PrometheusClient stubClient = new PrometheusClient(null) {
            @Override
            public Mono<String> instantQuery(String promQl, Instant evaluationTime) {
                executedQueries.add(promQl);
                capturedTimes.add(evaluationTime);
                return Mono.just("{\"status\":\"success\",\"data\":{\"result\":[]}}");
            }
        };

        MetricService metricService = new MetricService(
                stubClient,
                new PrometheusMetricParser(),
                "node-exporter",
                "spring-boot"
        );

        Instant from = Instant.ofEpochSecond(1764700000L);
        Instant to = Instant.ofEpochSecond(1764700300L); // 300s (5 minutes)

        SystemMetric metrics = metricService.collectSystemMetrics(from, to);

        // Unavailable metrics must be null (never misleading 0.0 GB available RAM)
        assertNull(metrics.getMemoryAvailableInGB());
        assertNull(metrics.getCpuTotalUsageInPercent());
        assertTrue(metrics.getDiskReadLatencyInMs().isEmpty());

        assertTrue(capturedTimes.stream().allMatch(to::equals));
        assertTrue(executedQueries.stream().anyMatch(q -> q.contains("[300s]") && q.contains("avg_over_time(node_memory_MemAvailable_bytes")));
        assertTrue(executedQueries.stream().anyMatch(q -> q.contains("[300s]") && q.contains("node_cpu_seconds_total")));
    }

    private String vectorResponse(String value) {
        return "{\"status\":\"success\",\"data\":{\"resultType\":\"vector\",\"result\":[{\"metric\":{},\"value\":[1764700000,\"" + value + "\"]}]}}";
    }

    private String labeledVectorResponse(String labelName, String labelValue, String value) {
        return "{\"status\":\"success\",\"data\":{\"resultType\":\"vector\",\"result\":[{\"metric\":{\"" + labelName + "\":\"" + labelValue + "\"},\"value\":[1764700000,\"" + value + "\"]}]}}";
    }
}
