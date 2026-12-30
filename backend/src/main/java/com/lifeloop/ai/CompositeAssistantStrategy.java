package com.lifeloop.ai;

import com.lifeloop.ai.AiProviderClient.ProviderUnavailableException;
import com.lifeloop.ai.AssistantDtos.AssistantMessageRequest;
import com.lifeloop.ai.AssistantDtos.AssistantMessageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * Primary conversational AI orchestrator combining deterministic safety/module handling
 * with an optional zero-budget LLM adapter (e.g., local Ollama).
 *
 * Safety guarantees:
 * - Local rules ALWAYS run first for security guardrails (Password Vault, sensitive documents),
 *   multi-turn slot filling, confirmations, and live MySQL-backed module operations.
 * - For open-ended general conversation, tries the configured AI provider if enabled.
 * - Gracefully degrades on provider outages, timeouts, or HTTP 429 rate limits without
 *   crashing or inventing saved records.
 */
@Primary
@Service
public class CompositeAssistantStrategy implements AssistantStrategy {

    private static final Logger log = LoggerFactory.getLogger(CompositeAssistantStrategy.class);

    public static final String SYSTEM_PROMPT = """
            You are LIFELOOP, an intelligent personal and household life-management assistant.
            LIFELOOP is NOT a game — it is a real everyday productivity and digital memory companion.
            Help users manage memories (My Memory), documents, finances (Money Management),
            household responsibilities, important days, and recurring reminders.
            Communicate naturally, warmly, and concisely. Understand English and Tamil/Tanglish when used.
            CRITICAL SAFETY RULES:
            - Never invent saved records or claim that a record was saved or an action succeeded unless the backend explicitly confirms it.
            - Never expose passwords, credentials, PINs, OTPs, private documents, or another user's data.
            - For saving notes, money records, important days, or reminders, encourage the user to state the details so LIFELOOP can show a confirmation prompt before saving.
            """;

    private static final String GROUNDED_SEARCH_PROMPT = """
            You are LIFELOOP, a friendly personal assistant summarizing database results for the signed-in user.
            The facts provided under "FACTS" were securely retrieved from the user's own LIFELOOP account.
            Summarize them naturally in 1 or 2 short sentences.
            Always include every exact date (YYYY-MM-DD) and every exact ₹ amount from FACTS.
            Do NOT add any extra facts or numbers that are not in FACTS.
            """;

    private final LocalRuleAssistantStrategy localStrategy;
    private final AiProviderClient aiProviderClient;
    private final PersonalMemorySearchService personalSearchService;

    public CompositeAssistantStrategy(
            LocalRuleAssistantStrategy localStrategy,
            AiProviderClient aiProviderClient,
            PersonalMemorySearchService personalSearchService
    ) {
        this.localStrategy = localStrategy;
        this.aiProviderClient = aiProviderClient;
        this.personalSearchService = personalSearchService;
    }

    @Override
    public AssistantMessageResponse processMessage(Long userId, AssistantMessageRequest request, String ipAddress) {
        AssistantMessageResponse local = localStrategy.processMessage(userId, request, ipAddress);

        if (!aiProviderClient.isEnabled() || local.sensitive() || local.requiresConfirmation()) {
            return local;
        }

        // 1. Grounded natural-language phrasing for non-sensitive personal search hits
        if ("PERSONAL_SEARCH".equals(local.intent()) && local.reply() != null && !local.reply().isBlank()) {
            try {
                // Re-use ONLY the already-retrieved non-sensitive summary text (never raw private notes, OCR, or Vault data)
                String groundedPrompt = "QUESTION: " + request.message()
                        + "\nFACTS:\n" + local.reply()
                        + "\n\nAnswer the QUESTION using the FACTS above (keep all dates and ₹ amounts exact).";
                String phrased = aiProviderClient.generateReply(GROUNDED_SEARCH_PROMPT, groundedPrompt);
                if (!isGroundedSearchReply(phrased, local)) {
                    log.info("LLM reply failed factual grounding check (false refusal or missing date/amount); returning exact DB answer.");
                    return local.withProviderMeta("local-grounded", false, null);
                }
                return new AssistantMessageResponse(
                        phrased, phrased, local.detectedLanguage(),
                        local.intent(), local.module(), local.route(),
                        local.moduleReady(), false, false, null, local.matches(),
                        aiProviderClient.providerName(), false, null, null, local.extractedEntities()
                );
            } catch (ProviderUnavailableException ex) {
                log.info("AI provider '{}' unavailable for grounded search phrasing; returning exact deterministic answer.",
                        aiProviderClient.providerName());
                return local.withProviderMeta(
                        "local-fallback",
                        true,
                        "Optional AI model is unavailable — showing exact database results."
                );
            }
        }

        // 2. Open-ended general conversation only
        if (!"GENERAL".equals(local.intent())) {
            return local;
        }

        try {
            String reply = aiProviderClient.generateReply(SYSTEM_PROMPT, request.message());
            return new AssistantMessageResponse(
                    reply,
                    reply,
                    local.detectedLanguage(),
                    "GENERAL",
                    "ASSISTANT",
                    "/assistant",
                    true,
                    false,
                    false,
                    null,
                    local.matches(),
                    aiProviderClient.providerName(),
                    false,
                    null,
                    null,
                    local.extractedEntities()
            );
        } catch (ProviderUnavailableException ex) {
            log.info("AI provider '{}' unavailable (rateLimited={}); falling back to local assistant.",
                    aiProviderClient.providerName(), ex.isRateLimited());
            String notice = ex.isRateLimited()
                    ? "AI provider rate limit reached — using LIFELOOP's local assistant instead."
                    : "Optional AI model is unavailable — using LIFELOOP's local assistant instead.";
            return local.withProviderMeta("local-fallback", true, notice);
        }
    }

    /**
     * Guard against small-model false refusals or dropped critical facts (dates / ₹ amounts).
     * Ensures the user ALWAYS receives accurate database-backed facts.
     */
    private boolean isGroundedSearchReply(String phrased, AssistantMessageResponse local) {
        if (phrased == null || phrased.isBlank()) return false;
        String lower = phrased.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("cannot provide")
                || lower.contains("can't provide")
                || lower.contains("not available in the retrieved")
                || lower.contains("don't have access")
                || lower.contains("do not have access")
                || lower.contains("cannot access")
                || lower.contains("unable to retrieve")
                || lower.contains("not found in the retrieved")) {
            return false;
        }
        java.util.Map<String, String> entities = local.extractedEntities();
        if (entities != null) {
            String date = entities.get("Date");
            if (date != null && !date.isBlank() && !phrased.contains(date)) {
                return false;
            }
            String amount = entities.get("Amount");
            if (amount != null && !amount.isBlank()) {
                String numeric = amount.replace("₹", "").trim();
                String compact = numeric.endsWith(".00") ? numeric.substring(0, numeric.length() - 3) : numeric;
                if (!phrased.contains(numeric) && !phrased.contains(compact)) {
                    return false;
                }
            }
        }
        return true;
    }
}
