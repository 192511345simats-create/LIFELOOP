package com.lifeloop.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Optional zero-budget local Ollama adapter. Disabled by default when AI_PROVIDER=local.
 * Fails fast with short timeouts so the assistant seamlessly falls back to local rule handling.
 */
@Component
public class OllamaProviderClient implements AiProviderClient {

    private final String providerMode;
    private final String baseUrl;
    private final String model;
    private final int readTimeoutSeconds;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OllamaProviderClient(
            @Value("${lifeloop.ai.provider:local}") String providerMode,
            @Value("${lifeloop.ai.ollama.base-url:http://localhost:11434}") String baseUrl,
            @Value("${lifeloop.ai.ollama.model:llama3.2:1b}") String model,
            @Value("${lifeloop.ai.ollama.timeout-seconds:30}") int timeoutSeconds,
            ObjectMapper objectMapper
    ) {
        this.providerMode = providerMode == null ? "local" : providerMode.trim().toLowerCase();
        this.baseUrl = baseUrl == null ? "http://localhost:11434" : baseUrl.trim().replaceAll("/+$", "");
        this.model = model == null ? "llama3.2:1b" : model.trim();
        this.readTimeoutSeconds = Math.max(2, timeoutSeconds);
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(5, this.readTimeoutSeconds)))
                .build();
    }

    @Override
    public String providerName() {
        return "ollama";
    }

    public String getModel() {
        return model;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    @Override
    public boolean isEnabled() {
        return "ollama".equals(providerMode);
    }

    @Override
    public String generateReply(String systemPrompt, String userMessage) {
        if (!isEnabled()) {
            throw new ProviderUnavailableException("Ollama provider is disabled.", false);
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "model", model,
                    "system", systemPrompt,
                    "prompt", userMessage,
                    "stream", false,
                    "options", Map.of(
                            "temperature", 0.4,
                            "num_predict", 220
                    )
            ));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/generate"))
                    .timeout(Duration.ofSeconds(readTimeoutSeconds))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 429) {
                throw new ProviderUnavailableException("AI provider rate limit reached.", true);
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ProviderUnavailableException("AI provider returned HTTP " + response.statusCode(), false);
            }
            JsonNode json = objectMapper.readTree(response.body());
            if (json == null || !json.has("response")) {
                throw new ProviderUnavailableException("AI provider returned an invalid response payload.", false);
            }
            String text = json.path("response").asText("").trim();
            if (text.isBlank()) {
                throw new ProviderUnavailableException("AI provider returned an empty response.", false);
            }
            return text;
        } catch (ProviderUnavailableException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException("AI provider request interrupted.", ex);
        } catch (Exception ex) {
            throw new ProviderUnavailableException("AI provider is unreachable or timed out.", ex);
        }
    }
}
