package com.lifeloop.ai;

import com.lifeloop.ai.AssistantDtos.AssistantMessageRequest;
import com.lifeloop.ai.AssistantDtos.AssistantMessageResponse;

/**
 * Provider-independent AI companion strategy interface.
 * Implementations can be local rule-based fallback, Ollama, or approved external providers.
 */
public interface AssistantStrategy {
    AssistantMessageResponse processMessage(Long userId, AssistantMessageRequest request, String ipAddress);
}
