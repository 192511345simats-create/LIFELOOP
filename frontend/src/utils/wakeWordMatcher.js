export const WAKE_GREETING = "Hey! I'm listening. What can I do for you?";

export const SUPPORTED_LANGUAGES = [
  { code: 'auto', label: 'Auto-detect', speechLang: 'en-IN' },
  { code: 'en-IN', label: 'English (India)', speechLang: 'en-IN' },
  { code: 'ta-IN', label: 'தமிழ் (Tamil)', speechLang: 'ta-IN' },
  { code: 'tanglish', label: 'Tanglish (Tamil + English)', speechLang: 'en-IN' },
  { code: 'hi-IN', label: 'हिन्दी (Hindi)', speechLang: 'hi-IN' },
  { code: 'te-IN', label: 'తెలుగు (Telugu)', speechLang: 'te-IN' },
  { code: 'kn-IN', label: 'ಕನ್ನಡ (Kannada)', speechLang: 'kn-IN' },
];

const WAKE_PATTERNS = [
  /\b(?:hey|hi|ok|okay|hello)\s+(?:life\s*loop|lifeloop|live\s*loop|lyf\s*loop|life\s*lube|lifeloo|lifelu|life\s*look)\b/i,
  /\blifeloop\b/i,
  /\blife\s+loop\b/i,
  /(?:ஹே|ஹலோ|ஓகே)?\s*(?:லைஃப்\s*லூப்|லைப்\s*லூப்)/i,
  /(?:हे|हाय|ओके)?\s*(?:लाइफ\s*लूप|लाइफलूप)/i,
  /(?:హే|హలో)?\s*(?:లైఫ్\s*లూప్|లైఫ్‌లూప్)/i,
  /(?:ಹೇ|ಹಲೋ)?\s*(?:ಲೈಫ್\s*ಲೂಪ್|ಲೈಫ್‌ಲೂಪ್)/i,
];

/**
 * Checks whether a transcript contains the "Hey LIFELOOP" wake phrase
 * and returns any command spoken immediately after the wake phrase.
 */
export function matchWakePhrase(transcript) {
  if (!transcript || typeof transcript !== 'string') {
    return { matched: false, remainder: '' };
  }

  const normalized = transcript.trim();
  for (const pattern of WAKE_PATTERNS) {
    const match = pattern.exec(normalized);
    if (match) {
      const after = normalized
        .slice(match.index + match[0].length)
        .replace(/^[\s,.:;!?-]+/, '')
        .trim();
      return { matched: true, remainder: after };
    }
  }
  return { matched: false, remainder: '' };
}

/**
 * Maps our language setting to a Web Speech BCP-47 locale tag.
 */
export function toSpeechLocale(langCode) {
  switch (langCode) {
    case 'ta-IN':
      return 'ta-IN';
    case 'hi-IN':
      return 'hi-IN';
    case 'te-IN':
      return 'te-IN';
    case 'kn-IN':
      return 'kn-IN';
    case 'tanglish':
    case 'en-IN':
    case 'auto':
    default:
      return 'en-IN';
  }
}
