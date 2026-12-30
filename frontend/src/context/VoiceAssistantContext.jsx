import React, { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { api } from '../services/api';
import { useAuth } from './AuthContext';
import { WAKE_GREETING, matchWakePhrase, toSpeechLocale } from '../utils/wakeWordMatcher';
import {
  cancelSpeech,
  getSpeechRecognitionCtor,
  isSpeechRecognitionSupported,
  isSpeechSynthesisSupported,
  queryMicrophonePermission,
  requestMicrophonePermission,
  speakText,
  watchMicrophonePermission,
} from '../services/speechService';

const SETTINGS_KEY = 'lifeloop_voice_settings_v1';

const DEFAULT_SETTINGS = {
  wakeWordEnabled: false, // Always explicit opt-in; never secretly listen
  preferredLanguage: 'auto',
  speakReplies: true,
  muted: false,
  autoListenAfterWake: true,
};

function loadSettings() {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    return { ...DEFAULT_SETTINGS, ...JSON.parse(raw) };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

const VoiceAssistantContext = createContext(null);

/**
 * Global "Hey LIFELOOP" voice wake & conversational companion manager.
 *
 * Privacy & honesty guarantees:
 * - Wake-word detection defaults to OFF and requires explicit user opt-in.
 * - Uses browser-native Web Speech API (zero paid APIs, no audio uploaded to LIFELOOP backend).
 * - Only works while this browser tab is open & active in a supported browser (Chrome/Edge).
 * - Immediately stops if disabled or if microphone permission is revoked.
 */
export function VoiceAssistantProvider({ children }) {
  const { isAuthenticated } = useAuth();
  const [settings, setSettings] = useState(loadSettings);
  const [status, setStatus] = useState(
    isSpeechRecognitionSupported() ? 'idle' : 'unsupported'
  ); // idle | wake_listening | activated | command_listening | processing | speaking | error | unsupported
  const [panelOpen, setPanelOpen] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [permissionState, setPermissionState] = useState('prompt');
  const [interimTranscript, setInterimTranscript] = useState('');
  const [errorMessage, setErrorMessage] = useState('');
  const [messages, setMessages] = useState([]);
  const [busy, setBusy] = useState(false);

  const wakeRecRef = useRef(null);
  const cmdRecRef = useRef(null);
  const mountedRef = useRef(true);
  const activeModeRef = useRef('idle');
  const settingsRef = useRef(settings);
  const isAuthenticatedRef = useRef(isAuthenticated);

  settingsRef.current = settings;
  isAuthenticatedRef.current = isAuthenticated;

  const sttSupported = isSpeechRecognitionSupported();
  const ttsSupported = isSpeechSynthesisSupported();

  // Persist ONLY non-sensitive preference toggles
  useEffect(() => {
    try {
      localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
    } catch {
      // Ignore storage quota errors
    }
  }, [settings]);

  const stopWakeListener = useCallback(() => {
    const rec = wakeRecRef.current;
    wakeRecRef.current = null;
    if (rec) {
      rec.onend = null;
      rec.onerror = null;
      rec.onresult = null;
      try {
        rec.stop();
      } catch {
        // Ignore already-stopped recognition
      }
    }
  }, []);

  const stopCommandListener = useCallback(() => {
    const rec = cmdRecRef.current;
    cmdRecRef.current = null;
    if (rec) {
      rec.onend = null;
      rec.onerror = null;
      rec.onresult = null;
      try {
        rec.stop();
      } catch {
        // Ignore already-stopped recognition
      }
    }
  }, []);

  const setStatusSafe = useCallback((next) => {
    activeModeRef.current = next;
    if (mountedRef.current) setStatus(next);
  }, []);

  const appendMessage = useCallback((msg) => {
    if (!mountedRef.current) return;
    setMessages((prev) => [...prev.slice(-49), { id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`, timestamp: new Date().toISOString(), ...msg }]);
  }, []);

  // Forward declaration refs to avoid circular useCallback deps
  const startWakeListenerRef = useRef(() => {});
  const startCommandCaptureRef = useRef(() => {});

  const maybeResumeWake = useCallback(() => {
    if (!mountedRef.current) return;
    if (settingsRef.current.wakeWordEnabled && isSpeechRecognitionSupported()) {
      setTimeout(() => {
        if (mountedRef.current && settingsRef.current.wakeWordEnabled && activeModeRef.current === 'idle') {
          startWakeListenerRef.current();
        }
      }, 350);
    }
  }, []);

  const sendMessage = useCallback(
    async (rawText, { source = 'text', spokenResponse = true } = {}) => {
      const text = (rawText || '').trim();
      if (!text) return null;

      setErrorMessage('');
      setInterimTranscript('');
      appendMessage({ role: 'user', text, source });
      setBusy(true);
      setStatusSafe('processing');

      if (!isAuthenticatedRef.current) {
        const reply =
          'Please sign in to your LIFELOOP account so I can securely access your memories and keep your data private.';
        appendMessage({
          role: 'assistant',
          text: reply,
          route: '/login',
          module: 'AUTH',
          moduleReady: true,
        });
        setBusy(false);
        if (spokenResponse && settingsRef.current.speakReplies && !settingsRef.current.muted) {
          setStatusSafe('speaking');
          speakText(reply, settingsRef.current.preferredLanguage, {
            muted: settingsRef.current.muted,
            onEnd: () => {
              setStatusSafe('idle');
              maybeResumeWake();
            },
          });
        } else {
          setStatusSafe('idle');
          maybeResumeWake();
        }
        return null;
      }

      try {
        const res = await api.post('/assistant/message', {
          message: text,
          preferredLanguage: settingsRef.current.preferredLanguage,
          source,
        });

        appendMessage({
          role: 'assistant',
          text: res.reply,
          detectedLanguage: res.detectedLanguage,
          intent: res.intent,
          module: res.module,
          route: res.route,
          moduleReady: res.moduleReady,
          sensitive: res.sensitive,
          requiresConfirmation: res.requiresConfirmation,
          pendingAction: res.pendingAction || null,
          matches: res.matches || [],
          providerUsed: res.providerUsed || 'local',
          degradedMode: Boolean(res.degradedMode),
          providerNotice: res.providerNotice || null,
          missingSlot: res.missingSlot || null,
          extractedEntities: res.extractedEntities || null,
          actionStatus: res.requiresConfirmation ? 'pending' : null,
        });

        setBusy(false);

        const shouldSpeak =
          spokenResponse &&
          settingsRef.current.speakReplies &&
          !settingsRef.current.muted &&
          !res.sensitive; // Never read sensitive content aloud automatically

        if (shouldSpeak && res.spokenReply) {
          setStatusSafe('speaking');
          speakText(res.spokenReply, res.detectedLanguage || settingsRef.current.preferredLanguage, {
            muted: settingsRef.current.muted,
            onEnd: () => {
              setStatusSafe('idle');
              maybeResumeWake();
            },
          });
        } else {
          setStatusSafe('idle');
          maybeResumeWake();
        }

        return res;
      } catch (err) {
        let msg = 'Could not reach the LIFELOOP assistant service. Please try again.';
        if (err.status === 0) {
          msg = 'Cannot connect to the LIFELOOP backend on port 8080. Make sure the Spring Boot server is running.';
        } else if (err.status === 401) {
          msg = 'Your session expired. Please sign in again to talk to LIFELOOP.';
        } else if (err.status === 403) {
          msg = 'Security token mismatch (403). Please refresh the page and try again.';
        } else if (err.status === 404) {
          msg = 'The AI assistant endpoint is unavailable on the running backend. Restart the latest Spring Boot build and try again.';
        } else if (err.status >= 500) {
          msg = 'The LIFELOOP server hit an internal error while processing your message. Please check backend logs or restart the latest build.';
        } else if (err.message) {
          msg = err.message;
        }
        setErrorMessage(msg);
        appendMessage({ role: 'assistant', text: msg, isError: true });
        setBusy(false);
        setStatusSafe('error');
        return null;
      }
    },
    [appendMessage, maybeResumeWake, setStatusSafe]
  );

  const confirmPendingAction = useCallback(
    async (messageId, pendingAction) => {
      if (!pendingAction) return;
      setBusy(true);
      setErrorMessage('');
      try {
        const res = await api.post('/assistant/confirm', {
          actionType: pendingAction.actionType,
          title: pendingAction.title,
          content: pendingAction.content,
          category: pendingAction.category,
          recordType: pendingAction.recordType,
          personName: pendingAction.personName,
          amount: pendingAction.amount,
          transactionDate: pendingAction.transactionDate,
          expectedRepaymentDate: pendingAction.expectedRepaymentDate,
          financialRecordId: pendingAction.financialRecordId,
          eventCategory: pendingAction.eventCategory,
          eventDate: pendingAction.eventDate,
          eventTime: pendingAction.eventTime,
          eventRecurrence: pendingAction.eventRecurrence,
          reminderOffsetDays: pendingAction.reminderOffsetDays,
          reminderCategory: pendingAction.reminderCategory,
          reminderRecurrence: pendingAction.reminderRecurrence,
          reminderInterval: pendingAction.reminderInterval,
          reminderStartDate: pendingAction.reminderStartDate,
          reminderEndDate: pendingAction.reminderEndDate,
          reminderDueTime: pendingAction.reminderDueTime,
          reminderTimezone: pendingAction.reminderTimezone,
          reminderFollowUpEnabled: pendingAction.reminderFollowUpEnabled,
          documentDisplayName: pendingAction.documentDisplayName,
          documentCategory: pendingAction.documentCategory,
        });

        setMessages((prev) =>
          prev.map((m) =>
            m.id === messageId ? { ...m, actionStatus: 'confirmed', requiresConfirmation: false } : m
          )
        );
        appendMessage({
          role: 'assistant',
          text: res.message,
          route: res.route,
          module: pendingAction.module,
          moduleReady: true,
        });
        if (settingsRef.current.speakReplies && !settingsRef.current.muted && res.spokenMessage) {
          setStatusSafe('speaking');
          speakText(res.spokenMessage, settingsRef.current.preferredLanguage, {
            muted: settingsRef.current.muted,
            onEnd: () => {
              setStatusSafe('idle');
              maybeResumeWake();
            },
          });
        }
      } catch (err) {
        setErrorMessage(err.message || 'Could not complete the requested action.');
      } finally {
        setBusy(false);
      }
    },
    [appendMessage, maybeResumeWake, setStatusSafe]
  );

  const cancelPendingAction = useCallback(
    (messageId) => {
      setMessages((prev) =>
        prev.map((m) =>
          m.id === messageId ? { ...m, actionStatus: 'cancelled', requiresConfirmation: false } : m
        )
      );
      appendMessage({ role: 'assistant', text: 'Okay, I cancelled that. Nothing was saved.' });
    },
    [appendMessage]
  );

  const startCommandCapture = useCallback(() => {
    const SpeechRecognition = getSpeechRecognitionCtor();
    if (!SpeechRecognition) {
      setErrorMessage('Speech recognition is not supported in this browser. Try Chrome or Edge.');
      setStatusSafe('unsupported');
      return;
    }

    stopWakeListener();
    stopCommandListener();
    setInterimTranscript('');
    setErrorMessage('');

    const rec = new SpeechRecognition();
    rec.lang = toSpeechLocale(settingsRef.current.preferredLanguage);
    rec.continuous = false;
    rec.interimResults = true;
    rec.maxAlternatives = 1;

    let finalText = '';

    rec.onstart = () => setStatusSafe('command_listening');
    rec.onresult = (event) => {
      let interim = '';
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const chunk = event.results[i][0]?.transcript || '';
        if (event.results[i].isFinal) {
          finalText += ` ${chunk}`;
        } else {
          interim += chunk;
        }
      }
      if (mountedRef.current) {
        setInterimTranscript((finalText + ' ' + interim).trim());
      }
    };
    rec.onerror = (event) => {
      if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
        setPermissionState('denied');
        setSettings((prev) => ({ ...prev, wakeWordEnabled: false }));
        setErrorMessage('Microphone permission was revoked or blocked. Wake listening stopped.');
      } else if (event.error !== 'no-speech' && event.error !== 'aborted') {
        setErrorMessage('Could not capture your voice. Please try again.');
      }
      setStatusSafe('idle');
      setInterimTranscript('');
    };
    rec.onend = () => {
      cmdRecRef.current = null;
      const captured = finalText.trim();
      setInterimTranscript('');
      if (captured) {
        sendMessage(captured, { source: 'voice', spokenResponse: true });
      } else if (mountedRef.current && activeModeRef.current === 'command_listening') {
        setStatusSafe('idle');
        maybeResumeWake();
      }
    };

    cmdRecRef.current = rec;
    try {
      rec.start();
    } catch {
      setStatusSafe('idle');
    }
  }, [maybeResumeWake, sendMessage, setStatusSafe, stopCommandListener, stopWakeListener]);

  startCommandCaptureRef.current = startCommandCapture;

  const triggerActivation = useCallback(
    (trailingCommand = '') => {
      stopWakeListener();
      stopCommandListener();
      cancelSpeech();
      setPanelOpen(true);
      setShowSettings(false);
      setErrorMessage('');
      setStatusSafe('activated');

      appendMessage({ role: 'assistant', text: WAKE_GREETING, isWakeGreeting: true });

      if (trailingCommand) {
        sendMessage(trailingCommand, { source: 'voice', spokenResponse: true });
        return;
      }

      if (settingsRef.current.speakReplies && !settingsRef.current.muted && isSpeechSynthesisSupported()) {
        setStatusSafe('speaking');
        speakText(WAKE_GREETING, settingsRef.current.preferredLanguage, {
          muted: settingsRef.current.muted,
          onEnd: () => {
            if (mountedRef.current && settingsRef.current.autoListenAfterWake && activeModeRef.current === 'speaking') {
              startCommandCaptureRef.current();
            } else {
              setStatusSafe('idle');
            }
          },
        });
      } else if (settingsRef.current.autoListenAfterWake) {
        startCommandCaptureRef.current();
      } else {
        setStatusSafe('idle');
      }
    },
    [appendMessage, sendMessage, setStatusSafe, stopCommandListener, stopWakeListener]
  );

  const startWakeListener = useCallback(() => {
    const SpeechRecognition = getSpeechRecognitionCtor();
    if (!SpeechRecognition) {
      setStatusSafe('unsupported');
      return;
    }

    stopCommandListener();
    stopWakeListener();

    const rec = new SpeechRecognition();
    rec.lang = toSpeechLocale(settingsRef.current.preferredLanguage);
    rec.continuous = true;
    rec.interimResults = true;
    rec.maxAlternatives = 1;

    rec.onstart = () => {
      if (activeModeRef.current !== 'activated' && activeModeRef.current !== 'command_listening') {
        setStatusSafe('wake_listening');
      }
    };

    rec.onresult = (event) => {
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const transcript = event.results[i][0]?.transcript || '';
        const { matched, remainder } = matchWakePhrase(transcript);
        if (matched) {
          // Wait briefly if there's a trailing command only on final, otherwise activate immediately
          if (event.results[i].isFinal) {
            triggerActivation(remainder);
          } else if (!remainder) {
            triggerActivation('');
          }
          return;
        }
      }
    };

    rec.onerror = (event) => {
      if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
        setPermissionState('denied');
        setSettings((prev) => ({ ...prev, wakeWordEnabled: false }));
        setErrorMessage('Microphone permission denied. Wake-word detection has been turned off.');
        stopWakeListener();
        setStatusSafe('error');
      }
    };

    rec.onend = () => {
      wakeRecRef.current = null;
      // Only auto-restart if user explicitly kept wake-word enabled and we're still in wake mode
      if (
        mountedRef.current &&
        settingsRef.current.wakeWordEnabled &&
        activeModeRef.current === 'wake_listening' &&
        !document.hidden
      ) {
        setTimeout(() => {
          if (mountedRef.current && settingsRef.current.wakeWordEnabled && activeModeRef.current === 'wake_listening') {
            startWakeListenerRef.current();
          }
        }, 500);
      }
    };

    wakeRecRef.current = rec;
    try {
      rec.start();
    } catch {
      // Browser may block start without gesture
    }
  }, [setStatusSafe, stopCommandListener, stopWakeListener, triggerActivation]);

  startWakeListenerRef.current = startWakeListener;

  const stopAll = useCallback(() => {
    stopWakeListener();
    stopCommandListener();
    cancelSpeech();
    setInterimTranscript('');
    setBusy(false);
    setStatusSafe(sttSupported ? 'idle' : 'unsupported');
  }, [setStatusSafe, stopCommandListener, stopWakeListener, sttSupported]);

  const toggleWakeWord = useCallback(async () => {
    if (!sttSupported) {
      setErrorMessage('Voice wake-word detection is not supported in this browser. Try Chrome or Edge.');
      setStatusSafe('unsupported');
      return false;
    }

    if (settingsRef.current.wakeWordEnabled) {
      setSettings((prev) => ({ ...prev, wakeWordEnabled: false }));
      stopAll();
      return false;
    }

    setErrorMessage('');
    const perm = await requestMicrophonePermission();
    setPermissionState(perm.status);
    if (!perm.granted) {
      setErrorMessage(perm.error);
      setStatusSafe('error');
      return false;
    }

    setSettings((prev) => ({ ...prev, wakeWordEnabled: true }));
    startWakeListener();
    return true;
  }, [setStatusSafe, startWakeListener, stopAll, sttSupported]);

  const activateNow = useCallback(async () => {
    if (!sttSupported) {
      setPanelOpen(true);
      setErrorMessage('Voice input is not supported in this browser. You can still type your message.');
      return;
    }
    const perm = await requestMicrophonePermission();
    setPermissionState(perm.status);
    if (!perm.granted) {
      setPanelOpen(true);
      setErrorMessage(perm.error);
      setStatusSafe('error');
      return;
    }
    triggerActivation('');
  }, [setStatusSafe, sttSupported, triggerActivation]);

  const toggleMute = useCallback(() => {
    setSettings((prev) => {
      const nextMuted = !prev.muted;
      if (nextMuted) cancelSpeech();
      return { ...prev, muted: nextMuted };
    });
  }, []);

  const updateSettings = useCallback((patch) => {
    setSettings((prev) => ({ ...prev, ...patch }));
  }, []);

  const clearConversation = useCallback(() => {
    setMessages([]);
    setErrorMessage('');
    if (isAuthenticatedRef.current) {
      api.post('/assistant/reset', {}).catch(() => {});
    }
  }, []);

  const speakMessage = useCallback(
    (text, langCode) => {
      if (!ttsSupported) {
        setErrorMessage('Text-to-speech is not supported in this browser.');
        return;
      }
      setStatusSafe('speaking');
      speakText(text, langCode || settingsRef.current.preferredLanguage, {
        muted: false,
        onEnd: () => {
          setStatusSafe('idle');
          maybeResumeWake();
        },
      });
    },
    [maybeResumeWake, setStatusSafe, ttsSupported]
  );

  // Monitor permission revocation & tab visibility
  useEffect(() => {
    mountedRef.current = true;
    queryMicrophonePermission().then((state) => {
      if (mountedRef.current) setPermissionState(state);
    });

    let cleanupWatch = () => {};
    watchMicrophonePermission((state) => {
      if (!mountedRef.current) return;
      setPermissionState(state);
      if (state === 'denied') {
        setSettings((prev) => ({ ...prev, wakeWordEnabled: false }));
        stopAll();
        setErrorMessage('Microphone permission was revoked. Hey LIFELOOP stopped listening.');
      }
    }).then((fn) => {
      cleanupWatch = fn;
    });

    const onVisibilityChange = () => {
      if (document.hidden) {
        stopWakeListener();
      } else if (settingsRef.current.wakeWordEnabled && activeModeRef.current === 'wake_listening') {
        startWakeListenerRef.current();
      }
    };
    document.addEventListener('visibilitychange', onVisibilityChange);

    return () => {
      mountedRef.current = false;
      cleanupWatch();
      document.removeEventListener('visibilitychange', onVisibilityChange);
      stopWakeListener();
      stopCommandListener();
      cancelSpeech();
    };
  }, [stopAll, stopCommandListener, stopWakeListener]);

  const isMicActive = status === 'wake_listening' || status === 'command_listening' || status === 'activated';

  return (
    <VoiceAssistantContext.Provider
      value={{
        sttSupported,
        ttsSupported,
        settings,
        updateSettings,
        status,
        isMicActive,
        panelOpen,
        setPanelOpen,
        showSettings,
        setShowSettings,
        permissionState,
        interimTranscript,
        errorMessage,
        setErrorMessage,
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
      }}
    >
      {children}
    </VoiceAssistantContext.Provider>
  );
}

export function useVoiceAssistant() {
  const ctx = useContext(VoiceAssistantContext);
  if (!ctx) throw new Error('useVoiceAssistant must be used inside VoiceAssistantProvider');
  return ctx;
}
