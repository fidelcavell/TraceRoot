package com.dev.RCA.helper;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrometheusMetricParserTest {

    private final PrometheusMetricParser parser = new PrometheusMetricParser();

    @Test
    void parsesValidSingleMetricValue() {
        String json = """
                {
                  "status": "success",
                  "data": {
                    "resultType": "vector",
                    "result": [
                      { "metric": {}, "value": [1764700000, "42.75"] }
                    ]
                  }
                }
                """;

        OptionalDouble value = parser.parseSingleValue(json);
        assertTrue(value.isPresent());
        assertEquals(42.75, value.getAsDouble(), 0.0001);
    }

    @Test
    void ignoresNaNAndInfiniteValuesInsteadOfReturningZeroOrNaN() {
        String nanJson = """
                {
                  "status": "success",
                  "data": {
                    "resultType": "vector",
                    "result": [
                      { "metric": {}, "value": [1764700000, "NaN"] }
                    ]
                  }
                }
                """;
        String infJson = """
                {
                  "status": "success",
                  "data": {
                    "resultType": "vector",
                    "result": [
                      { "metric": {}, "value": [1764700000, "+Inf"] }
                    ]
                  }
                }
                """;

        assertTrue(parser.parseSingleValue(nanJson).isEmpty());
        assertTrue(parser.parseSingleValue(infJson).isEmpty());
    }

    @Test
    void parsesLabeledDeviceMetricsAndSkipsNaNEntries() {
        String json = """
                {
                  "status": "success",
                  "data": {
                    "resultType": "vector",
                    "result": [
                      { "metric": { "device": "sda" }, "value": [1764700000, "3.25"] },
                      { "metric": { "device": "sdb" }, "value": [1764700000, "NaN"] }
                    ]
                  }
                }
                """;

        Map<String, Double> result = parser.parseLabeledValues(json, "device");
        assertEquals(1, result.size());
        assertEquals(3.25, result.get("sda"), 0.0001);
    }
}
