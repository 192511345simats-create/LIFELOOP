import React, { useState, useRef, useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Mic,
  MicOff,
  Send,
  StickyNote,
  Upload,
  KeyRound,
  BellPlus,
  BellRing,
  CalendarHeart,
  ArrowRight,
  Lock,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { api } from '../services/api';
import { CompanionAvatar } from '../components/brand/LifeLoopLogo';
import { formatCountdown, formatEventDate, getCategoryMeta } from '../utils/eventUtils';
import { formatInstant, getReminderCategoryMeta } from '../utils/reminderUtils';

const QUICK_ACTIONS = [
  {
    to: '/memory?action=new',
    label: 'Add Note',
    description: 'Save something to remember',
    icon: StickyNote,
  },
  {
    to: '/documents?action=upload',
    label: 'Upload Document',
    description: 'Bills, warranties & receipts',
    icon: Upload,
  },
  {
    to: '/vault?action=new',
    label: 'Save Password',
    description: 'Store securely in your vault',
    icon: KeyRound,
  },
  {
    to: '/reminders?action=new',
    label: 'Add Reminder',
    description: 'One-time or recurring',
    icon: BellPlus,
  },
];

function getGreeting() {
  const hour = new Date().getHours();
  if (hour < 12) return 'Good morning';
  if (hour < 17) return 'Good afternoon';
  return 'Good evening';
}

export function HomePage() {
  const { user, isAuthenticated, backendReachable } = useAuth();
  const [prompt, setPrompt] = useState('');
  const [listening, setListening] = useState(false);
  const [voiceNote, setVoiceNote] = useState('');
  const [upcomingEvents, setUpcomingEvents] = useState([]);
  const [eventsLoading, setEventsLoading] = useState(false);
  const [dueReminders, setDueReminders] = useState([]);
  const [remindersLoading, setRemindersLoading] = useState(false);
  const recognitionRef = useRef(null);
  const navigate = useNavigate();

  useEffect(() => {
    if (!isAuthenticated) {
      setUpcomingEvents([]);
      setDueReminders([]);
      return undefined;
    }
    let active = true;
    setEventsLoading(true);
    setRemindersLoading(true);
    api.get('/important-days/upcoming?limit=4')
      .then((data) => {
        if (active) setUpcomingEvents(Array.isArray(data) ? data : []);
      })
      .catch(() => {
        if (active) setUpcomingEvents([]);
      })
      .finally(() => {
        if (active) setEventsLoading(false);
      });

    api.get('/reminders/dashboard')
      .then((data) => {
        if (!active) return;
        const combined = [...(data?.overdue || []), ...(data?.today || [])].slice(0, 4);
        setDueReminders(combined);
      })
      .catch(() => {
        if (active) setDueReminders([]);
      })
      .finally(() => {
        if (active) setRemindersLoading(false);
      });
    return () => {
      active = false;
    };
  }, [isAuthenticated]);

  const firstName = user?.fullName?.trim()?.split(' ')[0];
  const greeting = firstName ? `${getGreeting()}, ${firstName}` : `${getGreeting()}`;

  const handleSubmit = (e) => {
    e.preventDefault();
    const trimmed = prompt.trim();
    if (!trimmed) return;
    navigate('/assistant', { state: { initialMessage: trimmed } });
  };

  const toggleVoiceInput = () => {
    const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRecognition) {
      setVoiceNote('Voice input is not supported in this browser. Try Chrome or Edge.');
      return;
    }

    if (listening && recognitionRef.current) {
      recognitionRef.current.stop();
      setListening(false);
      return;
    }

    setVoiceNote('');
    const recognition = new SpeechRecognition();
    recognition.lang = 'en-IN';
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;

    recognition.onstart = () => setListening(true);
    recognition.onresult = (event) => {
      const transcript = event.results?.[0]?.[0]?.transcript || '';
      if (transcript) {
        setPrompt((prev) => (prev ? `${prev} ${transcript}` : transcript));
      }
    };
    recognition.onerror = () => {
      setVoiceNote('Could not capture audio. Please check microphone permission.');
      setListening(false);
    };
    recognition.onend = () => setListening(false);

    recognitionRef.current = recognition;
    recognition.start();
  };

  return (
    <div className="space-y-8 animate-fade-in">
      {/* Greeting & Companion Header */}
      <section className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-center gap-4">
          <CompanionAvatar size={52} mood={listening ? 'listening' : 'calm'} />
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">
              {greeting}
            </h1>
            <p className="mt-1 text-sm text-ink-500">
              {isAuthenticated
                ? 'Tell me what you want to remember, organise, or be reminded about.'
                : 'Your personal companion to remember, protect, and remind you every day.'}
            </p>
          </div>
        </div>

        {!isAuthenticated && (
          <Link to="/register" className="btn-primary self-start sm:self-auto">
            Create free account
            <ArrowRight className="h-4 w-4" />
          </Link>
        )}
      </section>

      {/* Large AI Conversation Input */}
      <section className="surface-card p-4 sm:p-6 shadow-card border-brand-200/60 bg-gradient-to-b from-white to-lavender-50/40">
        <form onSubmit={handleSubmit} className="space-y-3">
          <label htmlFor="home-ai-input" className="sr-only">
            Talk to LIFELOOP
          </label>
          <textarea
            id="home-ai-input"
            rows={2}
            value={prompt}
            onChange={(e) => setPrompt(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                handleSubmit(e);
              }
            }}
            placeholder='Try: "Remind me on the 5th of every month to pay the electricity bill"'
            className="w-full resize-none rounded-xl border-0 bg-transparent px-2 py-1.5 text-base text-ink-900 placeholder:text-ink-400 focus:ring-0 sm:text-[17px]"
          />

          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-lavender-100 pt-3">
            <div className="flex items-center gap-2 text-xs text-ink-500">
              <span className="badge-soft">
                {listening ? 'Listening…' : 'Say "Hey LIFELOOP" • English • Tamil • Tanglish • Hindi'}
              </span>
              {!backendReachable && (
                <span className="hidden sm:inline text-ink-400">
                  Backend connects in Phase 2
                </span>
              )}
            </div>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={toggleVoiceInput}
                aria-label={listening ? 'Stop voice input' : 'Start voice input'}
                className={`inline-flex h-10 w-10 items-center justify-center rounded-xl border transition-all ${
                  listening
                    ? 'border-brand-500 bg-brand-700 text-white shadow-soft animate-pulse'
                    : 'border-lavender-200 bg-white text-ink-600 hover:bg-lavender-100 hover:text-brand-800'
                }`}
              >
                {listening ? <MicOff className="h-[18px] w-[18px]" /> : <Mic className="h-[18px] w-[18px]" />}
              </button>

              <button
                type="submit"
                disabled={!prompt.trim()}
                className="btn-primary h-10 px-4"
                aria-label="Send message to LIFELOOP"
              >
                <Send className="h-4 w-4" />
                <span>Send</span>
              </button>
            </div>
          </div>
        </form>

        {voiceNote && (
          <p className="mt-2.5 px-2 text-xs font-medium text-brand-700" role="status">
            {voiceNote}
          </p>
        )}
      </section>

      {/* Quick Actions */}
      <section aria-labelledby="quick-actions-heading" className="space-y-3.5">
        <h2 id="quick-actions-heading" className="text-sm font-semibold text-ink-700">
          Quick actions
        </h2>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {QUICK_ACTIONS.map(({ to, label, description, icon: Icon }) => (
            <Link
              key={to}
              to={to}
              className="surface-card group flex items-center gap-3.5 p-4 transition-all duration-150 hover:border-brand-300 hover:shadow-card"
            >
              <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-lavender-100 text-brand-700 transition-colors group-hover:bg-brand-700 group-hover:text-white">
                <Icon className="h-5 w-5" />
              </div>
              <div className="min-w-0">
                <p className="text-sm font-semibold text-ink-900">{label}</p>
                <p className="truncate text-xs text-ink-500">{description}</p>
              </div>
            </Link>
          ))}
        </div>
      </section>

      {/* Today's Reminders & Upcoming Events */}
      <section className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        <div className="surface-card p-5 sm:p-6">
          <div className="flex items-center justify-between border-b border-lavender-100 pb-3.5">
            <div className="flex items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-lavender-100 text-brand-700">
                <BellRing className="h-[18px] w-[18px]" />
              </div>
              <h2 className="text-base font-semibold text-ink-900">Today&apos;s reminders</h2>
            </div>
            <Link
              to="/reminders"
              className="inline-flex items-center gap-1 text-xs font-semibold text-brand-700 hover:text-brand-800"
            >
              View all
              <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          </div>

          {!isAuthenticated ? (
            <div className="flex flex-col items-center justify-center py-10 text-center">
              <Lock className="h-5 w-5 text-ink-400 mb-2" />
              <p className="text-sm font-medium text-ink-700">Sign in to view your reminders</p>
              <p className="mt-1 max-w-xs text-xs text-ink-500">
                Your private reminders are securely tied to your account.
              </p>
              <Link to="/login" className="btn-secondary mt-4 text-xs py-2">
                Sign in
              </Link>
            </div>
          ) : remindersLoading ? (
            <div className="py-10 text-center text-xs text-ink-500">Loading today&apos;s reminders…</div>
          ) : dueReminders.length === 0 ? (
            <div className="flex flex-col items-center justify-center py-10 text-center">
              <p className="text-sm font-medium text-ink-700">No reminders due today</p>
              <p className="mt-1 max-w-xs text-xs text-ink-500">
                Add a one-time or recurring reminder and LIFELOOP will keep track of it for you.
              </p>
              <Link to="/reminders?action=new" className="btn-secondary mt-4 text-xs py-2">
                Add a reminder
              </Link>
            </div>
          ) : (
            <ul className="divide-y divide-lavender-100 mt-1">
              {dueReminders.map((occ) => {
                const rMeta = getReminderCategoryMeta(occ.category);
                return (
                  <li key={occ.id} className="flex items-center justify-between gap-3 py-3">
                    <div className="min-w-0">
                      <Link
                        to="/reminders"
                        className="block truncate text-sm font-semibold text-ink-900 hover:text-brand-700"
                      >
                        {occ.title}
                      </Link>
                      <div className="mt-0.5 flex flex-wrap items-center gap-2 text-xs text-ink-500">
                        <span>{formatInstant(occ.effectiveDueAt, occ.timezone || user?.timezone || 'Asia/Kolkata')}</span>
                        <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold ${rMeta.badgeClass}`}>
                          {occ.categoryLabel || rMeta.label}
                        </span>
                      </div>
                    </div>
                    <span
                      className={`shrink-0 rounded-full px-2.5 py-1 text-[11px] font-semibold ${
                        occ.overdue ? 'bg-rose-100 text-rose-700' : 'bg-brand-700 text-white'
                      }`}
                    >
                      {occ.overdue ? 'Overdue' : 'Today'}
                    </span>
                  </li>
                );
              })}
            </ul>
          )}
        </div>

        <div className="surface-card p-5 sm:p-6">
          <div className="flex items-center justify-between border-b border-lavender-100 pb-3.5">
            <div className="flex items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-lavender-100 text-brand-700">
                <CalendarHeart className="h-[18px] w-[18px]" />
              </div>
              <h2 className="text-base font-semibold text-ink-900">Upcoming events</h2>
            </div>
            <Link
              to="/important-days"
              className="inline-flex items-center gap-1 text-xs font-semibold text-brand-700 hover:text-brand-800"
            >
              View calendar
              <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          </div>

          {!isAuthenticated ? (
            <div className="flex flex-col items-center justify-center py-10 text-center">
              <Lock className="h-5 w-5 text-ink-400 mb-2" />
              <p className="text-sm font-medium text-ink-700">Sign in to view upcoming events</p>
              <p className="mt-1 max-w-xs text-xs text-ink-500">
                Keep track of family birthdays, renewals, and personal milestones privately.
              </p>
              <Link to="/login" className="btn-secondary mt-4 text-xs py-2">
                Sign in
              </Link>
            </div>
          ) : eventsLoading ? (
            <div className="py-10 text-center text-xs text-ink-500">Loading upcoming events…</div>
          ) : upcomingEvents.length === 0 ? (
            <div className="flex flex-col items-center justify-center py-10 text-center">
              <p className="text-sm font-medium text-ink-700">No upcoming events saved</p>
              <p className="mt-1 max-w-xs text-xs text-ink-500">
                Save birthdays, anniversaries, exams, or deadlines so you never miss them.
              </p>
              <Link to="/important-days?action=new" className="btn-secondary mt-4 text-xs py-2">
                Add an important day
              </Link>
            </div>
          ) : (
            <ul className="divide-y divide-lavender-100 mt-1">
              {upcomingEvents.map((ev) => {
                const meta = getCategoryMeta(ev.category);
                return (
                  <li key={ev.id} className="flex items-center justify-between gap-3 py-3">
                    <div className="min-w-0">
                      <Link
                        to="/important-days"
                        className="block truncate text-sm font-semibold text-ink-900 hover:text-brand-700"
                      >
                        {ev.title}
                      </Link>
                      <div className="mt-0.5 flex flex-wrap items-center gap-2 text-xs text-ink-500">
                        <span>{formatEventDate(ev.nextOccurrenceDate || ev.eventDate)}</span>
                        <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold ${meta.badgeClass}`}>
                          {ev.categoryLabel || meta.shortLabel}
                        </span>
                      </div>
                    </div>
                    <span
                      className={`shrink-0 rounded-full px-2.5 py-1 text-[11px] font-semibold ${
                        ev.today
                          ? 'bg-brand-700 text-white'
                          : 'bg-lavender-100 text-brand-800'
                      }`}
                    >
                      {formatCountdown(ev.daysUntil, ev.today, ev.past)}
                    </span>
                  </li>
                );
              })}
            </ul>
          )}
        </div>
      </section>
    </div>
  );
}
