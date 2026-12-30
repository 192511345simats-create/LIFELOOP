package com.lifeloop.ai;

import com.lifeloop.ai.AssistantDtos.*;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AssistantStrategy assistantStrategy;
    private final AssistantActionExecutor actionExecutor;
    private final ConversationContextStore contextStore;
    private final AiProviderClient aiProviderClient;

    public AssistantController(
            AssistantStrategy assistantStrategy,
            AssistantActionExecutor actionExecutor,
            ConversationContextStore contextStore,
            AiProviderClient aiProviderClient
    ) {
        this.assistantStrategy = assistantStrategy;
        this.actionExecutor = actionExecutor;
        this.contextStore = contextStore;
        this.aiProviderClient = aiProviderClient;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        SecurityUtils.requireCurrentUserId();
        boolean externalEnabled = aiProviderClient.isEnabled();
        String model = (aiProviderClient instanceof OllamaProviderClient ollama && externalEnabled)
                ? ollama.getModel()
                : "local-rules";
        return ResponseEntity.ok(Map.of(
                "provider", externalEnabled ? aiProviderClient.providerName() : "local",
                "model", model,
                "externalProviderEnabled", externalEnabled,
                "requiresPaidApi", false,
                "multiTurnEnabled", true
        ));
    }

    @PostMapping("/message")
    public ResponseEntity<AssistantMessageResponse> message(
            @Valid @RequestBody AssistantMessageRequest request,
            HttpServletRequest httpRequest
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        return ResponseEntity.ok(assistantStrategy.processMessage(userId, request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/confirm")
    public ResponseEntity<AssistantConfirmResponse> confirm(
            @Valid @RequestBody AssistantConfirmRequest request,
            HttpServletRequest httpRequest
    ) {
        Long userId = SecurityUtils.requireCurrentUserId();
        AssistantConfirmResponse response = actionExecutor.execute(userId, request, httpRequest.getRemoteAddr());
        contextStore.clear(userId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/reset")
    public ResponseEntity<Map<String, Boolean>> reset() {
        contextStore.clear(SecurityUtils.requireCurrentUserId());
        return ResponseEntity.ok(Map.of("reset", true));
    }
}
