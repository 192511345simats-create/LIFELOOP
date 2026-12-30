package com.lifeloop.ai;

/**
 * Provider-independent adapter for optional free/local LLM backends (e.g., Ollama).
 * Must never require paid billing and must throw ProviderUnavailableException on
 * network errors, timeouts, or rate limits so LIFELOOP degrades gracefully.
 */
public interface AiProviderClient {

    String providerName();

    boolean isEnabled();

    String generateReply(String systemPrompt, String userMessage) throws ProviderUnavailableException;

    class ProviderUnavailableException extends RuntimeException {
        private final boolean rateLimited;

        public ProviderUnavailableException(String message, boolean rateLimited) {
            super(message);
            this.rateLimited = rateLimited;
        }

        public ProviderUnavailableException(String message, Throwable cause) {
            super(message, cause);
            this.rateLimited = false;
        }

        public boolean isRateLimited() {
            return rateLimited;
        }
    }
}
