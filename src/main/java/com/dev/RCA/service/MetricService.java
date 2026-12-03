package com.dev.RCA.service;

import com.dev.RCA.helper.PrometheusClient;
import com.dev.RCA.helper.PrometheusMetricParser;
import com.dev.RCA.model.SystemMetric;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;

@Service
public class MetricService {

    private static final String DEFAULT_WINDOW = "1m";
    private static final long MIN_WINDOW_SECONDS = 60L;
    private static final long MAX_WINDOW_SECONDS = 86400L;

    private final PrometheusClient prometheusClient;
    private final PrometheusMetricParser metricParser;
    private final String nodeExporterJob;
    private final String springBootJob;

    public MetricService(
            PrometheusClient prometheusClient,
            PrometheusMetricParser metricParser,
            @Value("${prometheus.job.node-exporter:node-exporter}") String nodeExporterJob,
            @Value("${prometheus.job.spring-boot:spring-boot}") String springBootJob
    ) {
        this.prometheusClient = prometheusClient;
        this.metricParser = metricParser;
        this.nodeExporterJob = nodeExporterJob;
        this.springBootJob = springBootJob;
    }

    public SystemMetric collectSystemMetrics() {
        return collectSystemMetrics(DEFAULT_WINDOW, null);
    }

    public SystemMetric collectSystemMetrics(Instant from, Instant to) {
        if (to == null) {
            return collectSystemMetrics();
        }
        String window = resolveWindow(from, to);
        return collectSystemMetrics(window, to);
    }

    private SystemMetric collectSystemMetrics(String window, Instant evaluationTime) {
        SystemMetric systemMetrics = new SystemMetric();
        systemMetrics.setMemoryAvailableInGB(getMemoryAvailableMetrics(window, evaluationTime));
        systemMetrics.setCpuTotalUsageInPercent(getCpuUsageMetrics(window, evaluationTime));
        systemMetrics.setNetworkTransmitterInKBps(getNetworkTransmitterMetrics(window, evaluationTime));
        systemMetrics.setDiskReadLatencyInMs(getDiskReadLatencyMetrics(window, evaluationTime));
        systemMetrics.setDiskWriteLatencyInMs(getDiskWriteLatencyMetrics(window, evaluationTime));

        systemMetrics.setAppProcessCpuUsageInPercent(getAppProcessCpuUsageMetrics(window, evaluationTime));
        systemMetrics.setJvmHeapUsageInPercent(getJvmHeapUsagePercentMetrics(window, evaluationTime));
        systemMetrics.setJvmHeapUsedInMB(getJvmHeapUsedInMBMetrics(window, evaluationTime));
        systemMetrics.setJvmLiveThreads(getJvmLiveThreadsMetrics(window, evaluationTime));
        systemMetrics.setHttpServer5xxPerSec(getHttpServer5xxRateMetrics(window, evaluationTime));
        return systemMetrics;
    }

    // --- Host / Infrastructure Metrics (node-exporter) ---

    public Double getCpuUsageMetrics() {
        return getCpuUsageMetrics(DEFAULT_WINDOW, null);
    }

    public Double getCpuUsageMetrics(String window, Instant evaluationTime) {
        String promQl = String.format(
                "100 - (avg(rate(node_cpu_seconds_total{job=\"%s\",mode=\"idle\"}[%s])) * 100)",
                nodeExporterJob, window
        );
        return querySingleValue(promQl, evaluationTime);
    }

    public Double getNetworkTransmitterMetrics() {
        return getNetworkTransmitterMetrics(DEFAULT_WINDOW, null);
    }

    public Double getNetworkTransmitterMetrics(String window, Instant evaluationTime) {
        String promQl = String.format(
                "sum(rate(node_network_transmit_bytes_total{job=\"%s\",device!=\"lo\"}[%s])) / 1024",
                nodeExporterJob, window
        );
        return querySingleValue(promQl, evaluationTime);
    }

    public Double getMemoryAvailableMetrics() {
        return getMemoryAvailableMetrics(DEFAULT_WINDOW, null);
    }

    public Double getMemoryAvailableMetrics(String window, Instant evaluationTime) {
        String promQl = evaluationTime == null
                ? String.format("node_memory_MemAvailable_bytes{job=\"%s\"} / 1024 / 1024 / 1024", nodeExporterJob)
                : String.format("avg_over_time(node_memory_MemAvailable_bytes{job=\"%s\"}[%s]) / 1024 / 1024 / 1024", nodeExporterJob, window);
        return querySingleValue(promQl, evaluationTime);
    }

    public Map<String, Double> getDiskReadLatencyMetrics() {
        return getDiskReadLatencyMetrics(DEFAULT_WINDOW, null);
    }

    public Map<String, Double> getDiskReadLatencyMetrics(String window, Instant evaluationTime) {
        String promQl = String.format(
                "(rate(node_disk_read_time_seconds_total{job=\"%s\"}[%s]) / (rate(node_disk_reads_completed_total{job=\"%s\"}[%s]) > 0)) * 1000",
                nodeExporterJob, window, nodeExporterJob, window
        );
        return queryLabeledValues(promQl, "device", evaluationTime);
    }

    public Map<String, Double> getDiskWriteLatencyMetrics() {
        return getDiskWriteLatencyMetrics(DEFAULT_WINDOW, null);
    }

    public Map<String, Double> getDiskWriteLatencyMetrics(String window, Instant evaluationTime) {
        String promQl = String.format(
                "(rate(node_disk_write_time_seconds_total{job=\"%s\"}[%s]) / (rate(node_disk_writes_completed_total{job=\"%s\"}[%s]) > 0)) * 1000",
                nodeExporterJob, window, nodeExporterJob, window
        );
        return queryLabeledValues(promQl, "device", evaluationTime);
    }

    // --- Application / JVM Metrics (spring-boot /actuator/prometheus) ---

    public Double getAppProcessCpuUsageMetrics() {
        return getAppProcessCpuUsageMetrics(DEFAULT_WINDOW, null);
    }

    public Double getAppProcessCpuUsageMetrics(String window, Instant evaluationTime) {
        String promQl = evaluationTime == null
                ? String.format("process_cpu_usage{job=\"%s\"} * 100", springBootJob)
                : String.format("avg_over_time(process_cpu_usage{job=\"%s\"}[%s]) * 100", springBootJob, window);
        return querySingleValue(promQl, evaluationTime);
    }

    public Double getJvmHeapUsagePercentMetrics() {
        return getJvmHeapUsagePercentMetrics(DEFAULT_WINDOW, null);
    }

    public Double getJvmHeapUsagePercentMetrics(String window, Instant evaluationTime) {
        String promQl = evaluationTime == null
                ? String.format(
                        "(sum(jvm_memory_used_bytes{job=\"%s\",area=\"heap\"}) / sum(jvm_memory_max_bytes{job=\"%s\",area=\"heap\"} > 0)) * 100",
                        springBootJob, springBootJob
                )
                : String.format(
                        "(sum(avg_over_time(jvm_memory_used_bytes{job=\"%s\",area=\"heap\"}[%s])) / sum(avg_over_time(jvm_memory_max_bytes{job=\"%s\",area=\"heap\"}[%s]) > 0)) * 100",
                        springBootJob, window, springBootJob, window
                );
        return querySingleValue(promQl, evaluationTime);
    }

    public Double getJvmHeapUsedInMBMetrics() {
        return getJvmHeapUsedInMBMetrics(DEFAULT_WINDOW, null);
    }

    public Double getJvmHeapUsedInMBMetrics(String window, Instant evaluationTime) {
        String promQl = evaluationTime == null
                ? String.format("sum(jvm_memory_used_bytes{job=\"%s\",area=\"heap\"}) / 1024 / 1024", springBootJob)
                : String.format("sum(avg_over_time(jvm_memory_used_bytes{job=\"%s\",area=\"heap\"}[%s])) / 1024 / 1024", springBootJob, window);
        return querySingleValue(promQl, evaluationTime);
    }

    public Double getJvmLiveThreadsMetrics() {
        return getJvmLiveThreadsMetrics(DEFAULT_WINDOW, null);
    }

    public Double getJvmLiveThreadsMetrics(String window, Instant evaluationTime) {
        String promQl = evaluationTime == null
                ? String.format("jvm_threads_live_threads{job=\"%s\"}", springBootJob)
                : String.format("avg_over_time(jvm_threads_live_threads{job=\"%s\"}[%s])", springBootJob, window);
        return querySingleValue(promQl, evaluationTime);
    }

    public Double getHttpServer5xxRateMetrics() {
        return getHttpServer5xxRateMetrics(DEFAULT_WINDOW, null);
    }

    public Double getHttpServer5xxRateMetrics(String window, Instant evaluationTime) {
        String promQl = String.format(
                "(sum(rate(http_server_requests_seconds_count{job=\"%s\",status=~\"5..\"}[%s]))) or ((up{job=\"%s\"} == 1) * 0)",
                springBootJob, window, springBootJob
        );
        return querySingleValue(promQl, evaluationTime);
    }

    private Double querySingleValue(String promQl, Instant evaluationTime) {
        try {
            String json = prometheusClient
                    .instantQuery(promQl, evaluationTime)
                    .block();

            return metricParser
                    .parseSingleValue(json)
                    .stream()
                    .boxed()
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            System.err.println("Prometheus query failed [" + promQl + "]: " + e.getMessage());
            return null;
        }
    }

    private Map<String, Double> queryLabeledValues(String promQl, String labelName, Instant evaluationTime) {
        try {
            String json = prometheusClient
                    .instantQuery(promQl, evaluationTime)
                    .block();

            return metricParser.parseLabeledValues(json, labelName);
        } catch (Exception e) {
            System.err.println("Prometheus labeled query failed [" + promQl + "]: " + e.getMessage());
            return Collections.emptyMap();
        }
    }

    private String resolveWindow(Instant from, Instant to) {
        if (from == null || !to.isAfter(from)) {
            return DEFAULT_WINDOW;
        }
        long seconds = Duration.between(from, to).getSeconds();
        long clamped = Math.max(MIN_WINDOW_SECONDS, Math.min(seconds, MAX_WINDOW_SECONDS));
        return clamped + "s";
    }
}
