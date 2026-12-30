import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Mic,
  MicOff,
  Volume2,
  VolumeX,
  Square,
  Settings,
  X,
  ArrowUpRight,
  Check,
  ShieldCheck,
  Trash2,
  Send,
} from 'lucide-react';
import { useVoiceAssistant } from '../../context/VoiceAssistantContext';
import { CompanionAvatar } from '../brand/LifeLoopLogo';
import { VoiceSettingsPanel } from './VoiceSettingsPanel';

function statusMeta(status) {
  switch (status) {
    case 'wake_listening':
      return { label: 'Wake active — say "Hey LIFELOOP"', dot: 'bg-emerald-500 animate-pulse' };
    case 'activated':
      return { label: 'Activated!', dot: 'bg-brand-600 animate-pulse' };
    case 'command_listening':
      return { label: 'Listening to you…', dot: 'bg-brand-600 animate-pulse' };
    case 'processing':
      return { label: 'Thinking…', dot: 'bg-violet-500 animate-pulse' };
    case 'speaking':
      return { label: 'Speaking…', dot: 'bg-brand-500 animate-pulse' };
    case 'unsupported':
      return { label: 'Voice unsupported in this browser', dot: 'bg-amber-500' };
    case 'error':
      return { label: 'Needs attention', dot: 'bg-rose-500' };
    default:
      return { label: 'Ready', dot: 'bg-ink-300' };
  }
}

export function VoiceStatusPill() {
  const { status, settings, panelOpen, setPanelOpen, sttSupported } = useVoiceAssistant();
  const isWakeOn = settings.wakeWordEnabled && status === 'wake_listening';
  const isActive = status === 'command_listening' || status === 'activated' || status === 'speaking';

  return (
    <button
      type="button"
      onClick={() => setPanelOpen((prev) => !prev)}
      aria-label="Open Hey LIFELOOP voice assistant"
      aria-expanded={panelOpen}
      className={`inline-flex h-10 items-center gap-2 rounded-xl border px-3 text-xs font-semibold transition-all ${
        isActive
          ? 'border-brand-500 bg-brand-700 text-white shadow-soft'
          : isWakeOn
          ? 'border-emerald-300 bg-emerald-50 text-emerald-800 hover:bg-emerald-100'
          : 'border-lavender-200 bg-white text-ink-600 hover:bg-lavender-50 hover:text-brand-800'
      }`}
    >
      <span className="relative flex h-4 w-4 items-center justify-center">
        {sttSupported ? (
          <Mic className={`h-4 w-4 ${isActive ? 'animate-pulse' : ''}`} />
        ) : (
          <MicOff className="h-4 w-4" />
        )}
        {isWakeOn && (
          <span className="absolute -right-0.5 -top-0.5 h-2 w-2 rounded-full bg-emerald-500 ring-2 ring-white animate-pulse" />
        )}
      </span>
      <span className="hidden md:inline">
        {isActive
          ? 'Listening…'
          : isWakeOn
          ? 'Hey LIFELOOP On'
          : 'Hey LIFELOOP'}
      </span>
    </button>
  );
}

export function VoiceAssistantOverlay() {
  const {
    status,
    isMicActive,
    settings,
    panelOpen,
    setPanelOpen,
    showSettings,
    setShowSettings,
    interimTranscript,
    errorMessage,
    messages,
    busy,
    activateNow,
    startCommandCapture,
    stopAll,
    toggleMute,
    toggleWakeWord,
    sendMessage,
    confirmPendingAction,
    cancelPendingAction,
    clearConversation,
    speakMessage,
  } = useVoiceAssistant();

  const [typedText, setTypedText] = useState('');

  if (!panelOpen) return null;

  const handleManualSubmit = async (e) => {
    e.preventDefault();
    const text = typedText.trim();
    if (!text || busy) return;
    setTypedText('');
    await sendMessage(text, { source: 'text', spokenResponse: Boolean(settings.speakReplies && !settings.muted) });
  };

  const meta = statusMeta(status);
  const recentMessages = messages.slice(-8);

  return (
    <div
      className="fixed bottom-4 right-4 z-50 w-[calc(100vw-2rem)] max-w-md rounded-3xl border border-brand-200/80 bg-white shadow-float animate-fade-in overflow-hidden flex flex-col max-h-[82vh]"
      role="dialog"
      aria-label="Hey LIFELOOP voice assistant"
    >
      {/* Header */}
      <div className="flex items-center justify-between gap-2 border-b border-lavender-100 bg-gradient-to-r from-lavender-50 to-white px-4 py-3.5">
        <div className="flex items-center gap-3 min-w-0">
          <CompanionAvatar size={38} mood={isMicActive ? 'listening' : 'calm'} />
          <div className="min-w-0">
            <h2 className="text-sm font-bold text-ink-900">Hey LIFELOOP</h2>
            <p className="flex items-center gap-1.5 text-[11px] font-medium text-ink-500 truncate">
              <span className={`h-2 w-2 rounded-full shrink-0 ${meta.dot}`} />
              {meta.label}
            </p>
          </div>
        </div>

        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={() => setShowSettings((prev) => !prev)}
            className={`rounded-lg p-2 transition-colors ${
              showSettings ? 'bg-lavender-100 text-brand-800' : 'text-ink-500 hover:bg-lavender-100'
            }`}
            aria-label="Voice assistant settings"
            title="Voice settings"
          >
            <Settings className="h-4 w-4" />
          </button>
          <button
            type="button"
            onClick={() => setPanelOpen(false)}
            className="rounded-lg p-2 text-ink-500 hover:bg-lavender-100"
            aria-label="Close voice assistant panel"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>

      {/* Body */}
      <div className="flex-1 overflow-y-auto px-4 py-4 space-y-3">
        {showSettings ? (
          <VoiceSettingsPanel compact />
        ) : (
          <>
            {/* Listening Animation Bars */}
            {(status === 'command_listening' || status === 'activated' || status === 'speaking') && (
              <div className="flex flex-col items-center justify-center rounded-2xl bg-lavender-50 border border-lavender-200/80 py-4 px-3 gap-2">
                <div className="flex items-end gap-1.5 h-7" aria-hidden="true">
                  {[12, 22, 28, 18, 26, 14].map((h, idx) => (
                    <span
                      key={idx}
                      style={{ height: `${h}px`, animationDelay: `${idx * 110}ms` }}
                      className="w-1.5 rounded-full bg-gradient-to-t from-brand-700 to-violet-400 animate-pulse"
                    />
                  ))}
                </div>
                <p className="text-xs font-medium text-brand-800 text-center">
                  {interimTranscript ||
                    (status === 'speaking' ? 'Responding aloud…' : 'Speak your request clearly…')}
                </p>
              </div>
            )}

            {/* Error Alert */}
            {errorMessage && (
              <div className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-700" role="alert">
                {errorMessage}
              </div>
            )}

            {/* Conversation Feed */}
            {recentMessages.length === 0 ? (
              <div className="py-5 text-center space-y-2">
                <p className="text-sm font-semibold text-ink-800">
                  {settings.wakeWordEnabled
                    ? 'Say "Hey LIFELOOP" anytime'
                    : 'Tap Talk or enable wake word'}
                </p>
                <p className="text-xs text-ink-500 max-w-xs mx-auto leading-relaxed">
                  Try: &ldquo;Remember this: buy milk today&rdquo;, &ldquo;Show my notes&rdquo;, or &ldquo;Remind me to pay the electricity bill&rdquo;.
                </p>
              </div>
            ) : (
              <div className="space-y-2.5">
                {recentMessages.map((m) => (
                  <div
                    key={m.id}
                    className={`flex ${m.role === 'user' ? 'justify-end' : 'justify-start'}`}
                  >
                    <div
                      className={`max-w-[88%] rounded-2xl px-3.5 py-2.5 text-xs leading-relaxed ${
                        m.role === 'user'
                          ? 'bg-brand-700 text-white rounded-br-sm'
                          : m.isError
                          ? 'bg-rose-50 text-rose-700 border border-rose-200 rounded-bl-sm'
                          : 'bg-lavender-100 text-ink-800 rounded-bl-sm'
                      }`}
                    >
                      <p>{m.text}</p>

                      {m.extractedEntities && Object.keys(m.extractedEntities).length > 0 && (
                        <div className="mt-2 flex flex-wrap gap-1">
                          {Object.entries(m.extractedEntities).map(([k, v]) => (
                            <span
                              key={k}
                              className="inline-flex items-center gap-1 rounded-full border border-lavender-200 bg-white px-2 py-0.5 text-[10px] font-medium text-ink-700"
                            >
                              <span className="text-ink-400">{k}:</span>
                              <span className="font-semibold text-brand-800">{v}</span>
                            </span>
                          ))}
                        </div>
                      )}

                      {m.degradedMode && m.providerNotice && (
                        <p className="mt-1.5 rounded-md border border-amber-200 bg-amber-50 px-2 py-1 text-[10px] text-amber-800">
                          {m.providerNotice}
                        </p>
                      )}

                      {m.matches?.length > 0 && (
                        <ul className="mt-2 space-y-1.5 border-t border-lavender-200 pt-2">
                          {m.matches.map((match) => (
                            <li key={match.id} className="rounded-lg bg-white px-2.5 py-1.5 text-[11px] text-ink-700">
                              <span className="font-semibold text-ink-900">{match.title}</span>
                              <p className="truncate text-ink-500">{match.snippet}</p>
                            </li>
                          ))}
                        </ul>
                      )}

                      {m.requiresConfirmation && m.pendingAction && m.actionStatus === 'pending' && (
                        <div className="mt-2.5 flex items-center gap-2 border-t border-lavender-200 pt-2">
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => confirmPendingAction(m.id, m.pendingAction)}
                            className="inline-flex items-center gap-1 rounded-lg bg-brand-700 px-2.5 py-1.5 text-[11px] font-semibold text-white hover:bg-brand-800 disabled:opacity-50"
                          >
                            <Check className="h-3 w-3" />
                            Confirm &amp; Save
                          </button>
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() => cancelPendingAction(m.id)}
                            className="rounded-lg bg-white px-2.5 py-1.5 text-[11px] font-semibold text-ink-600 border border-lavender-200 hover:bg-lavender-50"
                          >
                            Cancel
                          </button>
                        </div>
                      )}

                      <div className="mt-1.5 flex flex-wrap items-center gap-3">
                        {m.role === 'assistant' && !m.sensitive && (
                          <button
                            type="button"
                            onClick={() => speakMessage(m.text, m.detectedLanguage)}
                            className="inline-flex items-center gap-1 text-[10px] font-semibold text-brand-700 hover:text-brand-900"
                          >
                            <Volume2 className="h-3 w-3" />
                            Listen
                          </button>
                        )}
                        {m.route && m.route !== '/assistant' && (
                          <Link
                            to={m.route}
                            onClick={() => setPanelOpen(false)}
                            className="inline-flex items-center gap-1 text-[10px] font-semibold text-brand-700 hover:text-brand-900"
                          >
                            Open {m.module?.replace('_', ' ') || 'page'}
                            <ArrowUpRight className="h-3 w-3" />
                          </Link>
                        )}
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </>
        )}
      </div>

      {/* Footer Controls */}
      <div className="border-t border-lavender-100 bg-lavender-50/60 px-4 py-3 space-y-2.5">
        {!showSettings && (
          <form onSubmit={handleManualSubmit} className="flex items-center gap-1.5">
            <input
              type="text"
              value={typedText}
              onChange={(e) => setTypedText(e.target.value)}
              placeholder="Or type your request here…"
              aria-label="Type a message to LIFELOOP"
              disabled={busy}
              className="flex-1 rounded-xl border border-lavender-200 bg-white px-3 py-1.5 text-xs text-ink-900 placeholder:text-ink-400 focus:border-brand-500 focus:outline-none disabled:opacity-60"
            />
            <button
              type="submit"
              disabled={busy || !typedText.trim()}
              aria-label="Send message"
              className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-brand-700 text-white hover:bg-brand-800 disabled:opacity-40"
            >
              <Send className="h-3.5 w-3.5" />
            </button>
          </form>
        )}

        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            {status === 'command_listening' || status === 'speaking' ? (
              <button
                type="button"
                onClick={stopAll}
                className="inline-flex items-center gap-1.5 rounded-xl bg-rose-600 px-3 py-2 text-xs font-semibold text-white hover:bg-rose-700"
              >
                <Square className="h-3.5 w-3.5 fill-current" />
                Stop
              </button>
            ) : (
              <button
                type="button"
                onClick={messages.length > 0 ? startCommandCapture : activateNow}
                className="btn-primary py-2 px-3.5 text-xs"
              >
                <Mic className="h-3.5 w-3.5" />
                Talk
              </button>
            )}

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
              onClick={toggleWakeWord}
              className={`inline-flex h-9 items-center gap-1.5 rounded-xl border px-2.5 text-[11px] font-semibold transition-colors ${
                settings.wakeWordEnabled
                  ? 'border-emerald-300 bg-emerald-50 text-emerald-800'
                  : 'border-lavender-200 bg-white text-ink-600 hover:bg-lavender-100'
              }`}
              title="Toggle Hey LIFELOOP wake phrase"
            >
              {settings.wakeWordEnabled ? 'Wake On' : 'Wake Off'}
            </button>
          </div>

          <div className="flex items-center gap-1">
            {messages.length > 0 && !showSettings && (
              <button
                type="button"
                onClick={clearConversation}
                className="rounded-lg p-2 text-ink-400 hover:bg-lavender-100 hover:text-ink-700"
                aria-label="Clear voice conversation"
                title="Clear"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            )}
            <Link
              to="/assistant"
              onClick={() => setPanelOpen(false)}
              className="text-[11px] font-semibold text-brand-700 hover:text-brand-900 px-2 py-1"
            >
              Full view
            </Link>
          </div>
        </div>

        <p className="flex items-center justify-center gap-1.5 text-[10px] text-ink-500">
          <ShieldCheck className="h-3 w-3 text-brand-600 shrink-0" />
          Local browser recognition • Active tab only • Audio never uploaded
        </p>
      </div>
    </div>
  );
}
