package com.dev.RCA.helper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

@Component
public class PrometheusMetricParser {

    private final ObjectMapper mapper = new ObjectMapper();

    public OptionalDouble parseSingleValue(String json) {
        if (json == null || json.isBlank()) {
            return OptionalDouble.empty();
        }
        try {
            JsonNode result = mapper.readTree(json)
                    .path("data")
                    .path("result");

            if (!result.isArray() || result.isEmpty()) {
                return OptionalDouble.empty();
            }

            return parseFiniteDouble(result.get(0).path("value").get(1));
        } catch (Exception e) {
            return OptionalDouble.empty();
        }
    }

    public Map<String, Double> parseLabeledValues(String json, String labelName) {
        Map<String, Double> values = new HashMap<>();
        if (json == null || json.isBlank()) {
            return values;
        }

        try {
            JsonNode results = mapper.readTree(json)
                    .path("data")
                    .path("result");

            for (JsonNode item : results) {
                String label = item.path("metric")
                        .path(labelName)
                        .asText(null);

                if (label != null) {
                    OptionalDouble parsed = parseFiniteDouble(item.path("value").get(1));
                    parsed.ifPresent(value -> values.put(label, value));
                }
            }
        } catch (Exception ignored) {
            // Return whatever valid entries were parsed
        }
        return values;
    }

    private OptionalDouble parseFiniteDouble(JsonNode valueNode) {
        if (valueNode == null || valueNode.isNull()) {
            return OptionalDouble.empty();
        }
        String raw = valueNode.asText(null);
        if (raw == null || raw.isBlank()) {
            return OptionalDouble.empty();
        }
        try {
            double parsed = Double.parseDouble(raw);
            return Double.isFinite(parsed) ? OptionalDouble.of(parsed) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }
}
