package com.dev.RCA.service;

import com.dev.RCA.model.RootAnalyzeOutput;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.stream.Collectors;

@Service
public class GeminiService {

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public GeminiService(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper) {
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    public RootAnalyzeOutput analyzeLogs(String prompt) throws Exception {
        String rawResponse = chatClient.prompt()
                .user(prompt)
                .call()
                .content();

        if (rawResponse == null || rawResponse.isBlank()) {
            throw new IllegalStateException("Empty response received from Gemini API.");
        }

        // For LLM's response checking purpose:
        System.out.println(rawResponse);

        String cleanedResponse = Arrays.stream(rawResponse.split("\\R"))
                .filter(line -> {
                    String trimmed = line.trim();
                    return !trimmed.startsWith("//") && !trimmed.startsWith("```");
                })
                .collect(Collectors.joining("\n"))
                .trim();

        return objectMapper.readValue(cleanedResponse, RootAnalyzeOutput.class);
    }
}
