import React, { useEffect, useState } from 'react';
import { Mic, MicOff, Volume2, VolumeX, ShieldCheck, Info, RefreshCw } from 'lucide-react';
import { useVoiceAssistant } from '../../context/VoiceAssistantContext';
import { SUPPORTED_LANGUAGES } from '../../utils/wakeWordMatcher';
import { getTtsAvailabilityMap, requestMicrophonePermission } from '../../services/speechService';

export function VoiceSettingsPanel({ compact = false }) {
  const {
    sttSupported,
    ttsSupported,
    settings,
    updateSettings,
    permissionState,
    toggleWakeWord,
    toggleMute,
    errorMessage,
    setErrorMessage,
  } = useVoiceAssistant();

  const [ttsMap, setTtsMap] = useState({});
  const [checkingPerm, setCheckingPerm] = useState(false);

  useEffect(() => {
    const loadVoices = () => setTtsMap(getTtsAvailabilityMap());
    loadVoices();
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.addEventListener('voiceschanged', loadVoices);
      return () => window.speechSynthesis.removeEventListener('voiceschanged', loadVoices);
    }
    return undefined;
  }, []);

  const handleRecheckPermission = async () => {
    setCheckingPerm(true);
    setErrorMessage('');
    const result = await requestMicrophonePermission();
    if (!result.granted && result.error) setErrorMessage(result.error);
    setCheckingPerm(false);
  };

  return (
    <div className={compact ? 'space-y-4' : 'space-y-5'}>
      {/* Wake Word Toggle */}
      <div className="flex items-start justify-between gap-4 rounded-xl border border-lavender-200 bg-white p-4">
        <div className="min-w-0">
          <div className="flex items-center gap-2">
            {settings.wakeWordEnabled ? (
              <Mic className="h-4 w-4 text-brand-700" />
            ) : (
              <MicOff className="h-4 w-4 text-ink-400" />
            )}
            <p className="text-sm font-semibold text-ink-900">
              &ldquo;Hey LIFELOOP&rdquo; wake word
            </p>
          </div>
          <p className="mt-1 text-xs text-ink-500">
            Listen for &ldquo;Hey LIFELOOP&rdquo; using your browser&apos;s built-in speech engine.
          </p>
        </div>

        <button
          type="button"
          role="switch"
          aria-checked={settings.wakeWordEnabled}
          aria-label="Toggle Hey LIFELOOP wake-word detection"
          onClick={toggleWakeWord}
          disabled={!sttSupported}
          className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer items-center rounded-full transition-colors disabled:opacity-40 disabled:cursor-not-allowed ${
            settings.wakeWordEnabled ? 'bg-brand-700' : 'bg-lavender-200'
          }`}
        >
          <span
            className={`inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform ${
              settings.wakeWordEnabled ? 'translate-x-6' : 'translate-x-1'
            }`}
          />
        </button>
      </div>

      {/* Preferred Language */}
      <div className="rounded-xl border border-lavender-200 bg-white p-4 space-y-2.5">
        <label htmlFor="voice-language-select" className="block text-sm font-semibold text-ink-900">
          Voice language
        </label>
        <select
          id="voice-language-select"
          value={settings.preferredLanguage}
          onChange={(e) => updateSettings({ preferredLanguage: e.target.value })}
          className="input-field py-2 text-sm"
        >
          {SUPPORTED_LANGUAGES.map((lang) => (
            <option key={lang.code} value={lang.code}>
              {lang.label}
              {lang.code !== 'auto' && ttsSupported && ttsMap[lang.code] === false
                ? ' (TTS voice not installed)'
                : ''}
            </option>
          ))}
        </select>
        <p className="text-[11px] text-ink-500">
          Supports English, Tamil, colloquial Tanglish, Hindi, Telugu &amp; Kannada where browser voices and recognition are available.
        </p>
      </div>

      {/* Speech Output & Follow-up */}
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <button
          type="button"
          onClick={toggleMute}
          className="flex items-center justify-between rounded-xl border border-lavender-200 bg-white px-4 py-3 text-left transition-colors hover:bg-lavender-50"
        >
          <div className="flex items-center gap-2.5">
            {settings.muted ? (
              <VolumeX className="h-4 w-4 text-rose-600" />
            ) : (
              <Volume2 className="h-4 w-4 text-brand-700" />
            )}
            <span className="text-sm font-medium text-ink-800">
              {settings.muted ? 'Audio muted' : 'Audio enabled'}
            </span>
          </div>
          <span className="text-xs font-semibold text-brand-700">
            {settings.muted ? 'Unmute' : 'Mute'}
          </span>
        </button>

        <label className="flex items-center justify-between rounded-xl border border-lavender-200 bg-white px-4 py-3 cursor-pointer hover:bg-lavender-50">
          <span className="text-sm font-medium text-ink-800">Speak AI replies aloud</span>
          <input
            type="checkbox"
            checked={Boolean(settings.speakReplies)}
            onChange={(e) => updateSettings({ speakReplies: e.target.checked })}
            disabled={!ttsSupported}
            className="h-4 w-4 rounded border-lavender-300 text-brand-700 focus:ring-brand-500 disabled:opacity-40"
          />
        </label>

        <label className="flex items-center justify-between rounded-xl border border-lavender-200 bg-white px-4 py-3 cursor-pointer hover:bg-lavender-50 sm:col-span-2">
          <span className="text-sm font-medium text-ink-800">Auto-listen after wake greeting</span>
          <input
            type="checkbox"
            checked={settings.autoListenAfterWake}
            onChange={(e) => updateSettings({ autoListenAfterWake: e.target.checked })}
            className="h-4 w-4 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
          />
        </label>
      </div>

      {/* Browser Voice Availability Summary */}
      <div className="rounded-xl border border-lavender-200 bg-white p-3.5 space-y-2">
        <p className="text-xs font-semibold text-ink-800">Detected browser voice support</p>
        <div className="flex flex-wrap gap-1.5">
          {SUPPORTED_LANGUAGES.filter((l) => l.code !== 'auto').map((lang) => {
            const available = ttsSupported && ttsMap[lang.code] === true;
            return (
              <span
                key={lang.code}
                className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-medium ${
                  available
                    ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                    : 'border-lavender-200 bg-lavender-50 text-ink-500'
                }`}
              >
                <span className={`h-1.5 w-1.5 rounded-full ${available ? 'bg-emerald-500' : 'bg-ink-300'}`} />
                {lang.label.split(' ')[0]}
              </span>
            );
          })}
        </div>
        {!ttsSupported && (
          <p className="text-[11px] text-amber-700">Speech synthesis (TTS) is unavailable in this browser.</p>
        )}
      </div>

      {/* Microphone Permission Status */}
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-lavender-200 bg-lavender-50/70 px-4 py-3 text-xs">
        <div>
          <span className="font-semibold text-ink-800">Microphone permission: </span>
          <span
            className={
              permissionState === 'granted'
                ? 'font-semibold text-emerald-700'
                : permissionState === 'denied'
                ? 'font-semibold text-rose-600'
                : 'font-medium text-ink-600'
            }
          >
            {permissionState}
          </span>
        </div>
        <button
          type="button"
          onClick={handleRecheckPermission}
          disabled={checkingPerm}
          className="inline-flex items-center gap-1 font-semibold text-brand-700 hover:text-brand-900"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${checkingPerm ? 'animate-spin' : ''}`} />
          Check access
        </button>
      </div>

      {errorMessage && (
        <p className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700" role="alert">
          {errorMessage}
        </p>
      )}

      {/* Honest Browser & Privacy Disclosure */}
      <div className="space-y-2 rounded-xl border border-lavender-200 bg-lavender-50/60 p-3.5 text-[11px] leading-relaxed text-ink-600">
        <div className="flex items-start gap-2">
          <Info className="h-4 w-4 shrink-0 text-brand-700 mt-0.5" />
          <p>
            <strong>Active tab only:</strong> Browser wake-word detection uses the free Web Speech API ({sttSupported ? 'supported in this browser' : 'not supported — try Chrome or Edge'}). It works <strong>only while LIFELOOP is open and active</strong> — not when the browser is closed.
          </p>
        </div>
        <div className="flex items-start gap-2">
          <ShieldCheck className="h-4 w-4 shrink-0 text-brand-700 mt-0.5" />
          <p>
            <strong>Privacy first:</strong> Wake-word listening starts only when you turn it on. Microphone audio is never continuously uploaded to the LIFELOOP backend, and passwords are never spoken aloud.
          </p>
        </div>
      </div>
    </div>
  );
}
