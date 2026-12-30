package com.lifeloop.ai;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Lightweight, zero-dependency language detector supporting English, Tamil script,
 * colloquial Tanglish (with common spelling variations), Hindi, Telugu, and Kannada.
 */
@Component
public class LanguageDetector {

    private static final Set<String> TANGLISH_WORDS = Set.of(
            "pannu", "panu", "pannunga", "panunga", "panren", "pannitiya", "panniten", "pannen", "pannava", "pannanum", "panna", "panra",
            "illa", "illai", "seri", "sari", "aama", "aamam", "kandippa",
            "naalaikku", "naalaiku", "nalaiku", "naalaiki", "nalaiki", "nalaki", "innaikku", "innaiku", "inaiku", "iniki", "nethu", "neethu",
            "enaku", "enakku", "ennoda", "enoda", "ennudaiya", "unnoda", "unoda",
            "yenga", "enga", "yengae", "iruku", "irukku", "sollu", "sollunga", "veetla",
            "vecha", "vaichen", "vechiken", "vachiruken", "vachirukken", "vechiruken",
            "kuduthen", "kuduthan", "kudutha", "kodutha", "kudthan", "koduthen", "koduthan", "kuduthuten", "koduthuten", "kitta",
            "vaanginen", "vaangunen", "vanginen", "vangunen", "vaangiten", "vangiten", "vaanganum", "thiruppi",
            "marandhuten", "marakama", "marakkama", "nyabagam", "nyabaga", "vechuko", "vechiko", "paduthu",
            "kaasu", "panam", "rooba", "roobai", "ruba", "ruva", "selavu", "naan", "nan",
            "poda", "podu", "podanum", "kattanum", "katta", "kattu", "venum", "vendaam", "vendam",
            "kaalaila", "kalaila", "kaalai", "madhiyam", "saayangalam", "maalaikku", "raathiri",
            "mani", "manikku", "maniku", "thethi", "thedhi", "saavi", "savi",
            "annikku", "varusham", "maasam", "masam", "vaaram", "pirandhanaal",
            "nanban", "thambi", "akka", "anna", "amma", "appa", "adutha", "indha",
            "evlo", "evalo", "eppo", "eppa", "kaattu", "paakka"
    );

    // Safe contextual Tanglish marker for "en" (my) followed by a relationship noun
    private static final Pattern TANGLISH_POSSESSIVE_PATTERN = Pattern.compile(
            "\\b(?:en|ennoda|enoda)\\s+(?:friend|nanban|amma|appa|akka|anna|thambi|sister|brother|mom|dad|wife|husband|son|daughter|mama|athai|patti|thatha|boss|sir)\\b",
            Pattern.CASE_INSENSITIVE
    );

    public String detect(String text, String preferredLanguage) {
        if (text == null || text.isBlank()) {
            return normalizePreferred(preferredLanguage);
        }

        // Check Unicode script blocks first for reliable script detection
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0B80' && ch <= '\u0BFF') return "ta-IN"; // Tamil
            if (ch >= '\u0900' && ch <= '\u097F') return "hi-IN"; // Devanagari (Hindi)
            if (ch >= '\u0C00' && ch <= '\u0C7F') return "te-IN"; // Telugu
            if (ch >= '\u0C80' && ch <= '\u0CFF') return "kn-IN"; // Kannada
        }

        // Detect colloquial Tanglish using Latin-script Tamil markers
        String lower = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ");
        for (String token : lower.split("\\s+")) {
            if (TANGLISH_WORDS.contains(token)) {
                return "tanglish";
            }
        }
        if (TANGLISH_POSSESSIVE_PATTERN.matcher(lower).find()) {
            return "tanglish";
        }

        if (preferredLanguage != null && !preferredLanguage.isBlank() && !"auto".equalsIgnoreCase(preferredLanguage)) {
            return normalizePreferred(preferredLanguage);
        }
        return "en-IN";
    }

    private static final Pattern NEUTRAL_SLOT_REPLY_PATTERN = Pattern.compile(
            "^(?:\\d{4}-\\d{2}-\\d{2}|(?:rs\\.?|inr|₹)?\\s*\\d+(?:\\.\\d{1,2})?(?:\\s*(?:rupees|rs\\.?|inr|am|pm))?|tomorrow|tmrw|tmr|today|tdy|yesterday|(?:next\\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|(?:at\\s+)?\\d{1,2}(?::\\d{2})?(?:\\s*(?:am|pm))?|(?:(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+\\d{1,2}(?:st|nd|rd|th)?(?:[,\\s]+\\d{4})?)|(?:\\d{1,2}(?:st|nd|rd|th)?\\s+(?:of\\s+)?(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*(?:[,\\s]+\\d{4})?)|yes|yeah|yep|yup|no|nope|ok|okay|sure|confirm|cancel|stop)[!.,\\s]*$",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Preserves the active multi-turn conversation language ONLY when the user replies
     * with a language-neutral slot value (date, time, amount, yes/no/cancel).
     * Blank wake greetings and new English sentences do NOT inherit a prior language.
     */
    public String detectWithContext(String text, String preferredLanguage, String activeConversationLang) {
        if (text == null || text.isBlank()) {
            return normalizePreferred(preferredLanguage);
        }
        String detected = detect(text, "auto");
        if (!"en-IN".equals(detected)) {
            return detected;
        }
        if (activeConversationLang != null && !activeConversationLang.isBlank() && !"en-IN".equals(activeConversationLang)) {
            String trimmed = text.trim();
            if (NEUTRAL_SLOT_REPLY_PATTERN.matcher(trimmed).matches()) {
                return activeConversationLang;
            }
        }
        return detect(text, preferredLanguage);
    }

    private String normalizePreferred(String preferred) {
        if (preferred == null || preferred.isBlank() || "auto".equalsIgnoreCase(preferred)) {
            return "en-IN";
        }
        return switch (preferred.toLowerCase(Locale.ROOT)) {
            case "ta", "ta-in" -> "ta-IN";
            case "tanglish" -> "tanglish";
            case "hi", "hi-in" -> "hi-IN";
            case "te", "te-in" -> "te-IN";
            case "kn", "kn-in" -> "kn-IN";
            default -> "en-IN";
        };
    }
}
