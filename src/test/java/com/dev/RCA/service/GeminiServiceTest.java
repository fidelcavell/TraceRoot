package com.dev.RCA.service;

import com.dev.RCA.model.RootAnalyzeOutput;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class GeminiServiceTest {

    @Test
    void parsesJsonResponseIntoRootAnalyzeOutput() throws Exception {
        String json = """
                ```json
                {
                  "summary": "Database connection timeout detected.",
                  "extra_field": "ignored",
                  "root_cause_list": [
                    {
                      "root_cause": "Database constraint or connectivity issue",
                      "affected_component": "PostgreSQL",
                      "fix_steps": ["Check DB pool settings"],
                      "incident_summary": "Connection timed out",
                      "prevention_recommendation": "Add connection health check",
                      "contributing_factors": "High latency",
                      "level": "ERROR",
                      "confidence": 0.9
                    }
                  ]
                }
                ```
                """;

        ChatModel stubChatModel = prompt -> new ChatResponse(
                List.of(new Generation(new AssistantMessage(json)))
        );

        GeminiService geminiService = new GeminiService(ChatClient.builder(stubChatModel), new ObjectMapper());
        RootAnalyzeOutput output = geminiService.analyzeLogs("Analyze test log");

        assertNotNull(output);
        assertEquals("Database connection timeout detected.", output.getSummary());
        assertEquals(1, output.getRootCauseList().size());
        assertEquals("PostgreSQL", output.getRootCauseList().get(0).getAffectedComponent());
        assertEquals(0.9, output.getRootCauseList().get(0).getConfidence());
    }
}
