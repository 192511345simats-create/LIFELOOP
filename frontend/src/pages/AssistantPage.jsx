import React, { useState, useEffect, useRef } from 'react';
import { Link, useLocation } from 'react-router-dom';
import {
  Mic,
  MicOff,
  Send,
  Volume2,
  VolumeX,
  Square,
  Check,
  ArrowUpRight,
  Settings,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import { CompanionAvatar } from '../components/brand/LifeLoopLogo';
import { useVoiceAssistant } from '../context/VoiceAssistantContext';

export function AssistantPage() {
  const location = useLocation();
  const {
    status,
    isMicActive,
    settings,
    interimTranscript,
    errorMessage,
    messages,
    busy,
    toggleWakeWord,
    activateNow,
    startCommandCapture,
    stopAll,
    toggleMute,
    sendMessage,
    confirmPendingAction,
    cancelPendingAction,
    clearConversation,
    speakMessage,
    setPanelOpen,
    setShowSettings,
  } = useVoiceAssistant();

  const [input, setInput] = useState('');
  const sentInitialRef = useRef(false);
  const endRef = useRef(null);

  useEffect(() => {
    const initial = location.state?.initialMessage;
    if (initial && !sentInitialRef.current) {
      sentInitialRef.current = true;
      sendMessage(initial, { source: 'text', spokenResponse: false });
    }
  }, [location.state, sendMessage]);

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages, interimTranscript]);

  const handleSend = async (e) => {
    e.preventDefault();
    const text = input.trim();
    if (!text || busy) return;
    setInput('');
    await sendMessage(text, { source: 'text', spokenResponse: true });
  };

  const handleOpenSettings = () => {
    setShowSettings(true);
    setPanelOpen(true);
  };

  return (
    <div className="flex flex-col h-[calc(100vh-140px)] min-h-[500px] space-y-4 animate-fade-in">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3.5">
          <CompanionAvatar size={46} mood={isMicActive ? 'listening' : 'calm'} />
          <div>
            <h1 className="text-xl font-bold text-ink-900 sm:text-2xl">AI Assistant</h1>
            <p className="text-xs text-ink-500 sm:text-sm">
              Say &ldquo;Hey LIFELOOP&rdquo; or type in English, Tamil, Tanglish, Hindi, Telugu &amp; Kannada.
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={toggleWakeWord}
            className={`inline-flex items-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-semibold transition-colors ${
              settings.wakeWordEnabled
                ? 'border-emerald-300 bg-emerald-50 text-emerald-800 hover:bg-emerald-100'
                : 'border-lavender-200 bg-white text-ink-700 hover:bg-lavender-50'
            }`}
          >
            {settings.wakeWordEnabled ? <Mic className="h-3.5 w-3.5" /> : <MicOff className="h-3.5 w-3.5" />}
            {settings.wakeWordEnabled ? 'Hey LIFELOOP: On' : 'Enable Wake Word'}
          </button>

          <button
            type="button"
            onClick={toggleMute}
            aria-label={settings.muted ? 'Unmute voice responses' : 'Mute voice responses'}
            className="inline-flex h-9 w-9 items-center justify-center rounded-xl border border-lavender-200 bg-white text-ink-600 hover:bg-lavender-100"
            title={settings.muted ? 'Unmute' : 'Mute'}
          >
            {settings.muted ? <VolumeX className="h-4 w-4 text-rose-600" /> : <Volume2 className="h-4 w-4" />}
          </button>

          <button
            type="button"
            onClick={handleOpenSettings}
            aria-label="Voice assistant settings"
            className="inline-flex h-9 w-9 items-center justify-center rounded-xl border border-lavender-200 bg-white text-ink-600 hover:bg-lavender-100"
            title="Voice settings"
          >
            <Settings className="h-4 w-4" />
          </button>

          {messages.length > 0 && (
            <button
              type="button"
              onClick={clearConversation}
              aria-label="Clear conversation"
              className="inline-flex h-9 w-9 items-center justify-center rounded-xl border border-lavender-200 bg-white text-ink-500 hover:bg-rose-50 hover:text-rose-600"
              title="Clear conversation"
            >
              <Trash2 className="h-4 w-4" />
            </button>
          )}
        </div>
      </div>

      {/* Privacy & Honest Scope Bar */}
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-lavender-200 bg-lavender-100/70 px-4 py-2.5 text-xs text-ink-700">
        <div className="flex items-center gap-2">
          <ShieldCheck className="h-4 w-4 shrink-0 text-brand-700" />
          <span>
            Browser wake word runs locally while this tab is active. Audio is never uploaded to the backend, and My Memory saves require your confirmation.
          </span>
        </div>
        <span className="font-semibold text-brand-800 capitalize">
          {status.replace('_', ' ')}
        </span>
      </div>

      {errorMessage && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-2.5 text-xs text-rose-700" role="alert">
          {errorMessage}
        </div>
      )}

      {/* Conversation Area */}
      <div className="surface-card flex-1 overflow-y-auto p-4 sm:p-6 space-y-4">
        {messages.length === 0 ? (
          <div className="flex h-full flex-col items-center justify-center text-center py-8">
            <CompanionAvatar size={56} mood={isMicActive ? 'listening' : 'calm'} />
            <p className="mt-4 text-base font-semibold text-ink-900">Start a conversation</p>
            <p className="mt-1.5 max-w-md text-sm text-ink-500">
              Try saying or typing: &ldquo;Remember this: bike service due next week&rdquo;, &ldquo;Show my notes&rdquo;, or enable &ldquo;Hey LIFELOOP&rdquo; for hands-free activation.
            </p>
          </div>
        ) : (
          messages.map((m) => (
            <div
              key={m.id}
              className={`flex ${m.role === 'user' ? 'justify-end' : 'justify-start'}`}
            >
              <div
                className={`max-w-[85%] rounded-2xl px-4 py-3 text-sm leading-relaxed sm:max-w-[75%] ${
                  m.role === 'user'
                    ? 'bg-brand-700 text-white rounded-br-md'
                    : m.isError
                    ? 'bg-rose-50 text-rose-700 border border-rose-200 rounded-bl-md'
                    : 'bg-lavender-100 text-ink-800 rounded-bl-md'
                }`}
              >
                <p>{m.text}</p>

                {m.extractedEntities && Object.keys(m.extractedEntities).length > 0 && (
                  <div className="mt-2.5 flex flex-wrap gap-1.5">
                    {Object.entries(m.extractedEntities).map(([k, v]) => (
                      <span
                        key={k}
                        className="inline-flex items-center gap-1 rounded-full border border-lavender-200 bg-white px-2.5 py-0.5 text-[11px] font-medium text-ink-700"
                      >
                        <span className="text-ink-400">{k}:</span>
                        <span className="font-semibold text-brand-800">{v}</span>
                      </span>
                    ))}
                  </div>
                )}

                {m.missingSlot && (
                  <p className="mt-2 text-[11px] font-medium text-brand-700">
                    {m.missingSlot === 'clarification'
                      ? 'Reply with a number (e.g., 1, 2) to select a record, refine your search, or type “cancel”.'
                      : 'Reply below with the missing detail (or type “cancel”).'}
                  </p>
                )}

                {m.degradedMode && m.providerNotice && (
                  <p className="mt-2 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-1.5 text-[11px] text-amber-800">
                    {m.providerNotice}
                  </p>
                )}

                {m.matches?.length > 0 && (
                  <ul className="mt-3 space-y-2 border-t border-lavender-200 pt-2.5">
                    {m.matches.map((match) => (
                      <li key={match.id} className="rounded-xl bg-white px-3 py-2 text-xs text-ink-700">
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-semibold text-ink-900">{match.title}</span>
                          <span className="badge-soft text-[10px] py-0.5">{match.category}</span>
                        </div>
                        <p className="mt-0.5 text-ink-500">{match.snippet}</p>
                      </li>
                    ))}
                  </ul>
                )}

                {m.requiresConfirmation && m.pendingAction && m.actionStatus === 'pending' && (
                  <div className="mt-3 flex flex-wrap items-center gap-2 border-t border-lavender-200 pt-2.5">
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => confirmPendingAction(m.id, m.pendingAction)}
                      className="inline-flex items-center gap-1.5 rounded-xl bg-brand-700 px-3 py-1.5 text-xs font-semibold text-white hover:bg-brand-800 disabled:opacity-50"
                    >
                      <Check className="h-3.5 w-3.5" />
                      Confirm &amp; Save
                    </button>
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => cancelPendingAction(m.id)}
                      className="rounded-xl bg-white px-3 py-1.5 text-xs font-semibold text-ink-600 border border-lavender-200 hover:bg-lavender-50"
                    >
                      Cancel
                    </button>
                  </div>
                )}

                <div className="mt-2 flex flex-wrap items-center gap-3">
                  {m.role === 'assistant' && !m.sensitive && (
                    <button
                      type="button"
                      onClick={() => speakMessage(m.text, m.detectedLanguage)}
                      className="inline-flex items-center gap-1 text-[11px] font-medium text-brand-700 hover:text-brand-900"
                      aria-label="Read reply aloud"
                    >
                      <Volume2 className="h-3.5 w-3.5" />
                      Listen
                    </button>
                  )}
                  {m.route && m.route !== '/assistant' && (
                    <Link
                      to={m.route}
                      className="inline-flex items-center gap-1 text-[11px] font-medium text-brand-700 hover:text-brand-900"
                    >
                      Open {m.module?.replace('_', ' ') || 'module'}
                      <ArrowUpRight className="h-3.5 w-3.5" />
                    </Link>
                  )}
                  {m.detectedLanguage && m.role === 'assistant' && (
                    <span className="text-[10px] font-medium uppercase tracking-wide text-ink-400">
                      {m.detectedLanguage}
                    </span>
                  )}
                </div>
              </div>
            </div>
          ))
        )}

        {interimTranscript && (
          <div className="flex justify-end">
            <div className="max-w-[75%] rounded-2xl border border-brand-200 bg-lavender-50 px-4 py-2 text-xs italic text-brand-800">
              {interimTranscript}…
            </div>
          </div>
        )}
        <div ref={endRef} />
      </div>

      {/* Input Bar */}
      <form onSubmit={handleSend} className="surface-card p-3 flex items-center gap-2">
        <input
          type="text"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          placeholder="Message LIFELOOP…"
          className="flex-1 bg-transparent px-3 py-2 text-sm text-ink-900 placeholder:text-ink-400 focus:ring-0 border-0"
        />

        {status === 'command_listening' || status === 'speaking' ? (
          <button
            type="button"
            onClick={stopAll}
            aria-label="Stop listening or speaking"
            className="inline-flex h-10 w-10 items-center justify-center rounded-xl bg-rose-600 text-white hover:bg-rose-700"
          >
            <Square className="h-4 w-4 fill-current" />
          </button>
        ) : (
          <button
            type="button"
            onClick={messages.length > 0 ? startCommandCapture : activateNow}
            aria-label="Start voice input"
            className={`inline-flex h-10 w-10 items-center justify-center rounded-xl border transition-all ${
              isMicActive
                ? 'border-brand-500 bg-brand-700 text-white animate-pulse'
                : 'border-lavender-200 bg-white text-ink-600 hover:bg-lavender-100 hover:text-brand-800'
            }`}
          >
            <Mic className="h-[18px] w-[18px]" />
          </button>
        )}

        <button type="submit" disabled={!input.trim() || busy} className="btn-primary h-10 px-4">
          <Send className="h-4 w-4" />
          <span className="hidden sm:inline">{busy ? 'Thinking…' : 'Send'}</span>
        </button>
      </form>
    </div>
  );
}
