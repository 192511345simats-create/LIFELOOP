import { toSpeechLocale } from '../utils/wakeWordMatcher';

export function getSpeechRecognitionCtor() {
  if (typeof window === 'undefined') return null;
  return window.SpeechRecognition || window.webkitSpeechRecognition || null;
}

export function isSpeechRecognitionSupported() {
  return Boolean(getSpeechRecognitionCtor());
}

export function isSpeechSynthesisSupported() {
  return typeof window !== 'undefined' && 'speechSynthesis' in window;
}

/**
 * Explicitly requests microphone permission and immediately releases the probe stream.
 * Audio is NEVER recorded or uploaded to any server.
 */
export async function requestMicrophonePermission() {
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
    return { granted: false, status: 'unsupported', error: 'Microphone API is not available in this browser.' };
  }

  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    stream.getTracks().forEach((track) => track.stop());
    return { granted: true, status: 'granted', error: '' };
  } catch (err) {
    const name = err?.name || '';
    if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
      return {
        granted: false,
        status: 'denied',
        error: 'Microphone permission was denied. Enable it in your browser site settings to use Hey LIFELOOP.',
      };
    }
    if (name === 'NotFoundError') {
      return {
        granted: false,
        status: 'unavailable',
        error: 'No microphone was found on this device.',
      };
    }
    return {
      granted: false,
      status: 'error',
      error: 'Could not access the microphone. Check your browser and OS settings.',
    };
  }
}

export async function queryMicrophonePermission() {
  if (typeof navigator === 'undefined' || !navigator.permissions?.query) {
    return 'prompt';
  }
  try {
    const status = await navigator.permissions.query({ name: 'microphone' });
    return status.state; // 'granted' | 'denied' | 'prompt'
  } catch {
    return 'prompt';
  }
}

export async function watchMicrophonePermission(onStateChange) {
  if (typeof navigator === 'undefined' || !navigator.permissions?.query) {
    return () => {};
  }
  try {
    const status = await navigator.permissions.query({ name: 'microphone' });
    const handler = () => onStateChange(status.state);
    status.addEventListener('change', handler);
    return () => status.removeEventListener('change', handler);
  } catch {
    return () => {};
  }
}

/**
 * Picks the best available browser TTS voice for a given language code.
 */
export function pickVoiceForLocale(locale) {
  if (!isSpeechSynthesisSupported()) return null;
  const voices = window.speechSynthesis.getVoices() || [];
  if (voices.length === 0) return null;

  const target = toSpeechLocale(locale).toLowerCase();
  const base = target.split('-')[0];

  return (
    voices.find((v) => v.lang.toLowerCase() === target) ||
    voices.find((v) => v.lang.toLowerCase().startsWith(base)) ||
    voices.find((v) => v.lang.toLowerCase() === 'en-in') ||
    voices.find((v) => v.lang.toLowerCase().startsWith('en')) ||
    null
  );
}

export function getTtsAvailabilityMap() {
  if (!isSpeechSynthesisSupported()) return {};
  const voices = window.speechSynthesis.getVoices() || [];
  const has = (prefix) => voices.some((v) => v.lang.toLowerCase().startsWith(prefix));
  return {
    'en-IN': has('en'),
    'ta-IN': has('ta'),
    tanglish: has('en'),
    'hi-IN': has('hi'),
    'te-IN': has('te'),
    'kn-IN': has('kn'),
  };
}

export function cancelSpeech() {
  if (isSpeechSynthesisSupported()) {
    window.speechSynthesis.cancel();
  }
}

export function speakText(text, langCode = 'en-IN', { muted = false, onStart, onEnd } = {}) {
  if (muted || !text || !isSpeechSynthesisSupported()) {
    if (onEnd) onEnd();
    return;
  }

  try {
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    const locale = toSpeechLocale(langCode);
    utterance.lang = locale;
    const voice = pickVoiceForLocale(locale);
    if (voice) utterance.voice = voice;
    utterance.rate = 1.0;
    utterance.pitch = 1.0;

    let finished = false;
    const done = () => {
      if (finished) return;
      finished = true;
      if (onEnd) onEnd();
    };

    utterance.onstart = () => {
      if (onStart) onStart();
    };
    utterance.onend = done;
    utterance.onerror = done;

    window.speechSynthesis.speak(utterance);
  } catch {
    if (onEnd) onEnd();
  }
}
