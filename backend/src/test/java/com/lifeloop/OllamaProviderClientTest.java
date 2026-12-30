package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.ai.AiProviderClient.ProviderUnavailableException;
import com.lifeloop.ai.CompositeAssistantStrategy;
import com.lifeloop.ai.OllamaProviderClient;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class OllamaProviderClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private String startServer(int statusCode, String responseBody, AtomicReference<String> capturedRequest) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/generate", exchange -> {
            if (capturedRequest != null) {
                capturedRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void providerSelectionRespectsLocalVsOllama() {
        OllamaProviderClient disabled = new OllamaProviderClient("local", "http://localhost:11434", "llama3.2:1b", 4, objectMapper);
        assertThat(disabled.isEnabled()).isFalse();
        assertThatThrownBy(() -> disabled.generateReply("sys", "hi"))
                .isInstanceOf(ProviderUnavailableException.class);

        OllamaProviderClient enabled = new OllamaProviderClient("ollama", "http://localhost:11434/", "llama3.2:1b", 30, objectMapper);
        assertThat(enabled.isEnabled()).isTrue();
        assertThat(enabled.providerName()).isEqualTo("ollama");
        assertThat(enabled.getModel()).isEqualTo("llama3.2:1b");
        assertThat(enabled.getBaseUrl()).isEqualTo("http://localhost:11434");
    }

    @Test
    void systemPromptDescribesLifeLoopAccuratelyAndEnforcesSafety() {
        String prompt = CompositeAssistantStrategy.SYSTEM_PROMPT;
        assertThat(prompt)
                .containsIgnoringCase("NOT a game")
                .containsIgnoringCase("personal and household")
                .containsIgnoringCase("My Memory")
                .containsIgnoringCase("documents")
                .containsIgnoringCase("Money Management")
                .containsIgnoringCase("important days")
                .containsIgnoringCase("reminders")
                .containsIgnoringCase("Tamil/Tanglish")
                .containsIgnoringCase("passwords")
                .containsIgnoringCase("private documents")
                .containsIgnoringCase("another user's data")
                .containsIgnoringCase("backend explicitly confirms");
    }

    @Test
    void sendsExpectedPayloadAndParsesValidResponse() throws Exception {
        AtomicReference<String> captured = new AtomicReference<>();
        String baseUrl = startServer(200, "{\"response\":\"Hi! I can help you stay organised today.\"}", captured);

        OllamaProviderClient client = new OllamaProviderClient("ollama", baseUrl, "llama3.2:1b", 10, objectMapper);
        String reply = client.generateReply(CompositeAssistantStrategy.SYSTEM_PROMPT, "How can you help me?");

        assertThat(reply).isEqualTo("Hi! I can help you stay organised today.");
        JsonNode req = objectMapper.readTree(captured.get());
        assertThat(req.path("model").asText()).isEqualTo("llama3.2:1b");
        assertThat(req.path("stream").asBoolean()).isFalse();
        assertThat(req.path("system").asText()).containsIgnoringCase("NOT a game");
        assertThat(req.path("prompt").asText()).isEqualTo("How can you help me?");
    }

    @Test
    void handlesInvalidEmptyRateLimitServerErrorAndUnreachableGracefully() throws Exception {
        String invalidJsonUrl = startServer(200, "not-json", null);
        OllamaProviderClient c1 = new OllamaProviderClient("ollama", invalidJsonUrl, "llama3.2:1b", 5, objectMapper);
        assertThatThrownBy(() -> c1.generateReply("sys", "hi")).isInstanceOf(ProviderUnavailableException.class);
        tearDown();

        String missingFieldUrl = startServer(200, "{\"done\":true}", null);
        OllamaProviderClient c2 = new OllamaProviderClient("ollama", missingFieldUrl, "llama3.2:1b", 5, objectMapper);
        assertThatThrownBy(() -> c2.generateReply("sys", "hi")).isInstanceOf(ProviderUnavailableException.class);
        tearDown();

        String emptyUrl = startServer(200, "{\"response\":\"   \"}", null);
        OllamaProviderClient c3 = new OllamaProviderClient("ollama", emptyUrl, "llama3.2:1b", 5, objectMapper);
        assertThatThrownBy(() -> c3.generateReply("sys", "hi")).isInstanceOf(ProviderUnavailableException.class);
        tearDown();

        String rateLimitUrl = startServer(429, "{\"error\":\"rate limit\"}", null);
        OllamaProviderClient c4 = new OllamaProviderClient("ollama", rateLimitUrl, "llama3.2:1b", 5, objectMapper);
        assertThatThrownBy(() -> c4.generateReply("sys", "hi"))
                .isInstanceOf(ProviderUnavailableException.class)
                .matches(ex -> ((ProviderUnavailableException) ex).isRateLimited());
        tearDown();

        String serverErrUrl = startServer(500, "{\"error\":\"boom\"}", null);
        OllamaProviderClient c5 = new OllamaProviderClient("ollama", serverErrUrl, "llama3.2:1b", 5, objectMapper);
        assertThatThrownBy(() -> c5.generateReply("sys", "hi")).isInstanceOf(ProviderUnavailableException.class);
        tearDown();

        OllamaProviderClient unreachable = new OllamaProviderClient("ollama", "http://127.0.0.1:1", "llama3.2:1b", 2, objectMapper);
        assertThatThrownBy(() -> unreachable.generateReply("sys", "hi")).isInstanceOf(ProviderUnavailableException.class);
    }
}
