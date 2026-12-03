package com.dev.RCA.model;

import lombok.Data;

import java.util.Map;

@Data
public class SystemMetric {

    // Host / Infrastructure metrics (node-exporter)
    private Double memoryAvailableInGB;

    private Double cpuTotalUsageInPercent;

    private Double networkTransmitterInKBps;

    private Map<String, Double> diskReadLatencyInMs;

    private Map<String, Double> diskWriteLatencyInMs;

    // Application / JVM metrics (spring-boot /actuator/prometheus)
    private Double appProcessCpuUsageInPercent;

    private Double jvmHeapUsageInPercent;

    private Double jvmHeapUsedInMB;

    private Double jvmLiveThreads;

    private Double httpServer5xxPerSec;
}
