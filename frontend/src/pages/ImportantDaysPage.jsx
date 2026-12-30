import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  CalendarHeart,
  Calendar as CalendarIcon,
  List,
  Plus,
  Search,
  RefreshCw,
  Pencil,
  Trash2,
  X,
  Lock,
  Clock,
  Repeat,
  Bell,
  ChevronLeft,
  ChevronRight,
  CheckCircle2,
  AlertCircle,
  Info,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';
import {
  EVENT_CATEGORIES,
  REMINDER_OFFSET_PRESETS,
  WEEKDAY_LABELS,
  buildMonthCalendarGrid,
  formatCountdown,
  formatEventDate,
  formatEventTime,
  formatMonthHeading,
  formatReminderOffset,
  getCategoryMeta,
  getLocalTodayIso,
  getReminderPresetSelection,
} from '../utils/eventUtils';

const EMPTY_FORM = {
  title: '',
  description: '',
  eventDate: '',
  eventTime: '',
  category: 'BIRTHDAY',
  recurrenceType: 'YEARLY',
  reminderPreset: '1',
  customOffsetDays: '1',
};

function toTimeInput(value) {
  if (!value) return '';
  return String(value).slice(0, 5);
}

export function ImportantDaysPage() {
  const { isAuthenticated, user } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();

  const userTimezone = user?.timezone || 'Asia/Kolkata';
  const todayIso = useMemo(() => getLocalTodayIso(userTimezone), [userTimezone]);
  const [todayYear, todayMonthIndex] = useMemo(() => {
    const [y, m] = todayIso.split('-').map(Number);
    return [y, m - 1];
  }, [todayIso]);

  const [events, setEvents] = useState([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState('');

  const [viewMode, setViewMode] = useState('list'); // 'list' | 'calendar'
  const [calendarYear, setCalendarYear] = useState(todayYear);
  const [calendarMonth, setCalendarMonth] = useState(todayMonthIndex);
  const [selectedDayIso, setSelectedDayIso] = useState(todayIso);

  const [searchQuery, setSearchQuery] = useState('');
  const [selectedCategory, setSelectedCategory] = useState('ALL');
  const [selectedRecurrence, setSelectedRecurrence] = useState('ALL');
  const [showPast, setShowPast] = useState(false);

  const [feedback, setFeedback] = useState(null); // { type: 'success' | 'error', text: string }

  // Modal state
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState(EMPTY_FORM);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  // Delete confirmation state
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const showNotice = useCallback((type, text) => {
    setFeedback({ type, text });
  }, []);

  useEffect(() => {
    if (!feedback || feedback.type !== 'success') return undefined;
    const timer = setTimeout(() => setFeedback(null), 4000);
    return () => clearTimeout(timer);
  }, [feedback]);

  const fetchEvents = useCallback(async () => {
    if (!isAuthenticated) {
      setEvents([]);
      setLoadError('');
      return;
    }
    setLoading(true);
    setLoadError('');
    try {
      const params = new URLSearchParams();
      if (searchQuery.trim()) params.set('q', searchQuery.trim());
      if (selectedCategory !== 'ALL') params.set('category', selectedCategory);
      if (selectedRecurrence !== 'ALL') params.set('recurrence', selectedRecurrence);
      if (showPast || viewMode === 'calendar') params.set('includePast', 'true');

      const qs = params.toString();
      const data = await api.get(qs ? `/important-days?${qs}` : '/important-days');
      setEvents(Array.isArray(data) ? data : []);
    } catch (err) {
      setLoadError(
        err.status === 401
          ? 'Your session has expired. Please sign in again to view your important days.'
          : err.message || 'Could not load important days.'
      );
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated, searchQuery, selectedCategory, selectedRecurrence, showPast, viewMode]);

  useEffect(() => {
    const timer = setTimeout(() => {
      fetchEvents();
    }, 120);
    return () => clearTimeout(timer);
  }, [fetchEvents]);

  const openCreateModal = useCallback((prefillDate = '') => {
    setEditingId(null);
    setForm({
      ...EMPTY_FORM,
      eventDate: prefillDate || '',
    });
    setFormError('');
    setEditorOpen(true);
  }, []);

  const openEditModal = (event) => {
    const preset = getReminderPresetSelection(event.reminderOffsetDays);
    setEditingId(event.id);
    setForm({
      title: event.title || '',
      description: event.description || '',
      eventDate: event.eventDate || '',
      eventTime: toTimeInput(event.eventTime),
      category: event.category || 'CUSTOM',
      recurrenceType: event.recurrenceType || 'NONE',
      reminderPreset: preset,
      customOffsetDays:
        event.reminderOffsetDays !== null && event.reminderOffsetDays !== undefined
          ? String(event.reminderOffsetDays)
          : '',
    });
    setFormError('');
    setEditorOpen(true);
  };

  useEffect(() => {
    if (isAuthenticated && searchParams.get('action') === 'new') {
      openCreateModal();
      const next = new URLSearchParams(searchParams);
      next.delete('action');
      setSearchParams(next, { replace: true });
    }
  }, [isAuthenticated, searchParams, setSearchParams, openCreateModal]);

  const closeEditor = () => {
    if (saving) return;
    setEditorOpen(false);
    setEditingId(null);
    setFormError('');
  };

  const handleCategoryChange = (newCategory) => {
    setForm((prev) => {
      const next = { ...prev, category: newCategory };
      // Only auto-adjust recurrence & reminder default when creating a new event
      if (editingId === null) {
        if (newCategory === 'BIRTHDAY' || newCategory === 'ANNIVERSARY') {
          next.recurrenceType = 'YEARLY';
          if (prev.reminderPreset === '') {
            next.reminderPreset = '1';
            next.customOffsetDays = '1';
          }
        } else {
          next.recurrenceType = 'NONE';
        }
      }
      return next;
    });
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setFormError('');

    const title = form.title.trim();
    if (!title) {
      setFormError('Please enter an event title.');
      return;
    }
    if (!form.eventDate) {
      setFormError('Please choose an event date.');
      return;
    }

    let reminderOffsetDays = null;
    if (form.reminderPreset === 'custom') {
      if (form.customOffsetDays === '' || form.customOffsetDays === null) {
        setFormError('Please enter custom reminder days (0 to 365).');
        return;
      }
      const parsed = Number(form.customOffsetDays);
      if (!Number.isInteger(parsed) || parsed < 0 || parsed > 365) {
        setFormError('Reminder offset must be a whole number between 0 and 365 days.');
        return;
      }
      reminderOffsetDays = parsed;
    } else if (form.reminderPreset !== '') {
      reminderOffsetDays = Number(form.reminderPreset);
    }

    const payload = {
      title,
      description: form.description.trim() || null,
      eventDate: form.eventDate,
      eventTime: form.eventTime ? `${form.eventTime}:00` : null,
      category: form.category,
      recurrenceType: form.recurrenceType,
      reminderOffsetDays,
    };

    setSaving(true);
    try {
      if (editingId) {
        await api.put(`/important-days/${editingId}`, payload);
        showNotice('success', 'Event updated successfully.');
      } else {
        await api.post('/important-days', payload);
        showNotice('success', 'Event saved to Important Days.');
      }
      setEditorOpen(false);
      setEditingId(null);
      await fetchEvents();
    } catch (err) {
      setFormError(err.message || 'Could not save event. Please check your details.');
    } finally {
      setSaving(false);
    }
  };

  const confirmDelete = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await api.del(`/important-days/${deleteTarget.id}`);
      showNotice('success', `Deleted "${deleteTarget.title}".`);
      setDeleteTarget(null);
      await fetchEvents();
    } catch (err) {
      showNotice('error', err.message || 'Could not delete event.');
      setDeleteTarget(null);
    } finally {
      setDeleting(false);
    }
  };

  const handleScheduleReminder = async (event) => {
    try {
      await api.post(`/reminders/from-important-day/${event.id}`, {});
      showNotice('success', `Scheduled persistent reminder for "${event.title}". View it in Reminders.`);
    } catch (err) {
      showNotice('error', err.message || 'Could not schedule reminder for this event.');
    }
  };

  const upcomingCount = useMemo(
    () => events.filter((e) => !e.past).length,
    [events]
  );

  const visibleListEvents = useMemo(
    () => (showPast ? events : events.filter((e) => !e.past)),
    [events, showPast]
  );

  const calendarCells = useMemo(
    () => buildMonthCalendarGrid(calendarYear, calendarMonth, events, todayIso),
    [calendarYear, calendarMonth, events, todayIso]
  );

  const selectedDayEvents = useMemo(() => {
    const cell = calendarCells.find((c) => c.isoDate === selectedDayIso);
    return cell ? cell.events : [];
  }, [calendarCells, selectedDayIso]);

  const shiftMonth = (delta) => {
    const nextDate = new Date(Date.UTC(calendarYear, calendarMonth + delta, 1));
    setCalendarYear(nextDate.getUTCFullYear());
    setCalendarMonth(nextDate.getUTCMonth());
  };

  const jumpToToday = () => {
    setCalendarYear(todayYear);
    setCalendarMonth(todayMonthIndex);
    setSelectedDayIso(todayIso);
  };

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <header className="flex items-center gap-3.5">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700">
            <CalendarHeart className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Important Days</h1>
            <p className="text-sm text-ink-500">
              Birthdays, anniversaries, exams, meetings, appointments, and personal milestones.
            </p>
          </div>
        </header>

        <section className="surface-card flex flex-col items-center justify-center px-6 py-14 text-center">
          <div className="flex h-12 w-12 items-center justify-center rounded-full bg-lavender-100 text-brand-700 mb-3">
            <Lock className="h-5 w-5" />
          </div>
          <h2 className="text-base font-semibold text-ink-900">Sign in to manage your important days</h2>
          <p className="mt-1.5 max-w-md text-sm text-ink-500">
            Your family birthdays, exams, appointments, and yearly milestones are privately stored in your account.
          </p>
          <div className="mt-5 flex flex-wrap items-center justify-center gap-3">
            <Link to="/login" className="btn-primary">Sign in</Link>
            <Link to="/register" className="btn-secondary">Create free account</Link>
          </div>
        </section>
      </div>
    );
  }

  return (
    <div className="space-y-6 animate-fade-in">
      {/* Header */}
      <header className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-center gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700">
            <CalendarHeart className="h-6 w-6" />
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <h1 className="text-2xl font-bold tracking-tight text-ink-900">Important Days</h1>
              <span className="badge-soft">{upcomingCount} upcoming</span>
            </div>
            <p className="text-sm text-ink-500">
              Track birthdays, anniversaries, exams, meetings, and yearly milestones in chronological order.
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={fetchEvents}
            disabled={loading}
            className="btn-secondary px-3 py-2 text-sm"
            aria-label="Refresh events"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            <span className="hidden sm:inline">Refresh</span>
          </button>
          <button
            type="button"
            onClick={() => openCreateModal()}
            className="btn-primary py-2 text-sm"
          >
            <Plus className="h-4 w-4" />
            <span>Add Event</span>
          </button>
        </div>
      </header>

      {/* Reminder Engine Link Notice */}
      <div className="flex items-start gap-2.5 rounded-2xl border border-lavender-200 bg-lavender-50/70 px-4 py-3 text-xs text-ink-600">
        <Info className="mt-0.5 h-4 w-4 shrink-0 text-brand-700" />
        <p>
          Click the bell icon on any event to turn it into a persistent schedule inside the{' '}
          <Link to="/reminders" className="font-semibold text-brand-700 hover:underline">
            Reminder Engine
          </Link>
          , reusing its date, recurrence, and lead-time offset automatically.
        </p>
      </div>

      {/* Feedback Banner */}
      {feedback && (
        <div
          role="status"
          className={`flex items-center justify-between gap-3 rounded-xl border px-4 py-3 text-sm ${
            feedback.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-red-200 bg-red-50 text-red-800'
          }`}
        >
          <div className="flex items-center gap-2">
            {feedback.type === 'success' ? (
              <CheckCircle2 className="h-4 w-4 shrink-0" />
            ) : (
              <AlertCircle className="h-4 w-4 shrink-0" />
            )}
            <span>{feedback.text}</span>
          </div>
          <button
            type="button"
            onClick={() => setFeedback(null)}
            className="rounded-lg p-1 hover:bg-black/5"
            aria-label="Dismiss message"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* Controls & Filters */}
      <section className="surface-card p-4 space-y-3">
        <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
          <div className="relative flex-1 max-w-md">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-400" />
            <input
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search birthdays, exams, meetings…"
              className="input-field pl-9 py-2 text-sm"
              aria-label="Search important days"
            />
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <select
              value={selectedCategory}
              onChange={(e) => setSelectedCategory(e.target.value)}
              className="input-field w-auto py-2 text-sm"
              aria-label="Filter by category"
            >
              <option value="ALL">All categories</option>
              {EVENT_CATEGORIES.map((cat) => (
                <option key={cat.value} value={cat.value}>{cat.label}</option>
              ))}
            </select>

            <select
              value={selectedRecurrence}
              onChange={(e) => setSelectedRecurrence(e.target.value)}
              className="input-field w-auto py-2 text-sm"
              aria-label="Filter by recurrence"
            >
              <option value="ALL">All schedules</option>
              <option value="YEARLY">Yearly recurring</option>
              <option value="NONE">One-time</option>
            </select>

            <label className="inline-flex cursor-pointer items-center gap-2 rounded-xl border border-lavender-200 bg-white px-3 py-2 text-xs font-medium text-ink-700 hover:bg-lavender-50">
              <input
                type="checkbox"
                checked={showPast}
                onChange={(e) => setShowPast(e.target.checked)}
                className="h-3.5 w-3.5 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
              />
              Show past
            </label>

            <div className="inline-flex rounded-xl border border-lavender-200 bg-lavender-50 p-0.5" role="group" aria-label="View mode">
              <button
                type="button"
                onClick={() => setViewMode('list')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors ${
                  viewMode === 'list'
                    ? 'bg-white text-brand-800 shadow-sm'
                    : 'text-ink-600 hover:text-ink-900'
                }`}
              >
                <List className="h-3.5 w-3.5" />
                List
              </button>
              <button
                type="button"
                onClick={() => setViewMode('calendar')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors ${
                  viewMode === 'calendar'
                    ? 'bg-white text-brand-800 shadow-sm'
                    : 'text-ink-600 hover:text-ink-900'
                }`}
              >
                <CalendarIcon className="h-3.5 w-3.5" />
                Calendar
              </button>
            </div>
          </div>
        </div>
      </section>

      {/* Error State */}
      {loadError && (
        <div className="surface-card border-red-200 bg-red-50/70 p-5 flex items-center justify-between gap-4">
          <div className="flex items-start gap-2.5 text-sm text-red-800">
            <AlertCircle className="mt-0.5 h-5 w-5 shrink-0" />
            <p>{loadError}</p>
          </div>
          <button type="button" onClick={fetchEvents} className="btn-secondary text-xs py-1.5 shrink-0">
            Retry
          </button>
        </div>
      )}

      {/* Content */}
      {loading && events.length === 0 ? (
        <div className="surface-card py-16 flex items-center justify-center">
          <LifeLoopLoader label="Loading your important days…" />
        </div>
      ) : viewMode === 'list' ? (
        visibleListEvents.length === 0 ? (
          <section className="surface-card flex flex-col items-center justify-center px-6 py-14 text-center">
            <div className="flex h-12 w-12 items-center justify-center rounded-full bg-lavender-100 text-brand-700 mb-3">
              <CalendarHeart className="h-6 w-6" />
            </div>
            <h2 className="text-base font-semibold text-ink-900">No important days found</h2>
            <p className="mt-1 max-w-md text-sm text-ink-500">
              {searchQuery || selectedCategory !== 'ALL' || selectedRecurrence !== 'ALL'
                ? 'Try adjusting your search or filters.'
                : 'Add birthdays, anniversaries, exams, or meetings — or tell the AI Assistant "My best friend\'s birthday is December 25".'}
            </p>
            <button type="button" onClick={() => openCreateModal()} className="btn-primary mt-5 text-sm">
              <Plus className="h-4 w-4" />
              Add your first event
            </button>
          </section>
        ) : (
          <section className="space-y-3" aria-label="Important days list">
            {visibleListEvents.map((event) => {
              const meta = getCategoryMeta(event.category);
              const countdown = formatCountdown(event.daysUntil, event.today, event.past);
              const timeText = formatEventTime(event.eventTime);
              const isSoon = !event.past && event.daysUntil <= 7;

              return (
                <article
                  key={event.id}
                  className={`surface-card p-4 sm:p-5 transition-all hover:border-brand-300 ${
                    event.past ? 'opacity-75 bg-lavender-50/40' : ''
                  }`}
                >
                  <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                    <div className="space-y-2 min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <h3 className="text-base font-semibold text-ink-900 break-words">
                          {event.title}
                        </h3>
                        <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${meta.badgeClass}`}>
                          {event.categoryLabel || meta.label}
                        </span>
                        {event.recurrenceType === 'YEARLY' && (
                          <span className="inline-flex items-center gap-1 rounded-full border border-brand-200 bg-lavender-50 px-2.5 py-0.5 text-[11px] font-semibold text-brand-700">
                            <Repeat className="h-3 w-3" />
                            Yearly
                          </span>
                        )}
                      </div>

                      {event.description && (
                        <p className="text-sm text-ink-600 break-words">{event.description}</p>
                      )}

                      <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5 text-xs text-ink-500">
                        <span className="inline-flex items-center gap-1.5 font-medium text-ink-700">
                          <CalendarIcon className="h-3.5 w-3.5 text-brand-700" />
                          {formatEventDate(event.nextOccurrenceDate || event.eventDate)}
                          {event.recurrenceType === 'YEARLY' &&
                            event.nextOccurrenceDate &&
                            event.nextOccurrenceDate !== event.eventDate && (
                              <span className="font-normal text-ink-400">
                                (since {event.eventDate.slice(0, 4)})
                              </span>
                            )}
                        </span>

                        {timeText && (
                          <span className="inline-flex items-center gap-1">
                            <Clock className="h-3.5 w-3.5 text-ink-400" />
                            {timeText}
                          </span>
                        )}

                        {event.reminderOffsetDays !== null && event.reminderOffsetDays !== undefined && (
                          <span className="inline-flex items-center gap-1">
                            <Bell className="h-3.5 w-3.5 text-brand-600" />
                            {formatReminderOffset(event.reminderOffsetDays)}
                            {event.reminderTargetDate && !event.past && (
                              <span className="text-ink-400">
                                ({formatEventDate(event.reminderTargetDate)})
                              </span>
                            )}
                          </span>
                        )}
                      </div>
                    </div>

                    <div className="flex items-center justify-between sm:flex-col sm:items-end gap-2 shrink-0">
                      <span
                        className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-semibold ${
                          event.today
                            ? 'bg-brand-700 text-white'
                            : isSoon
                              ? 'bg-purple-100 text-brand-800'
                              : event.past
                                ? 'bg-slate-100 text-ink-500'
                                : 'bg-lavender-100 text-ink-700'
                        }`}
                      >
                        {countdown}
                      </span>

                      <div className="flex items-center gap-1">
                        <button
                          type="button"
                          onClick={() => handleScheduleReminder(event)}
                          className="rounded-lg p-2 text-ink-500 hover:bg-lavender-100 hover:text-brand-800 transition-colors"
                          title="Schedule reminder in Reminder Engine"
                          aria-label={`Schedule reminder for ${event.title}`}
                        >
                          <Bell className="h-4 w-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => openEditModal(event)}
                          className="rounded-lg p-2 text-ink-500 hover:bg-lavender-100 hover:text-brand-800 transition-colors"
                          aria-label={`Edit ${event.title}`}
                        >
                          <Pencil className="h-4 w-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => setDeleteTarget(event)}
                          className="rounded-lg p-2 text-ink-500 hover:bg-red-50 hover:text-red-700 transition-colors"
                          aria-label={`Delete ${event.title}`}
                        >
                          <Trash2 className="h-4 w-4" />
                        </button>
                      </div>
                    </div>
                  </div>
                </article>
              );
            })}
          </section>
        )
      ) : (
        /* Calendar View */
        <section className="grid grid-cols-1 gap-5 xl:grid-cols-3">
          <div className="surface-card p-4 sm:p-5 xl:col-span-2">
            <div className="flex items-center justify-between gap-2 pb-4">
              <h2 className="text-base font-semibold text-ink-900">
                {formatMonthHeading(calendarYear, calendarMonth)}
              </h2>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={jumpToToday}
                  className="btn-secondary px-2.5 py-1.5 text-xs"
                >
                  Today
                </button>
                <button
                  type="button"
                  onClick={() => shiftMonth(-1)}
                  className="rounded-xl border border-lavender-200 p-1.5 text-ink-600 hover:bg-lavender-100"
                  aria-label="Previous month"
                >
                  <ChevronLeft className="h-4 w-4" />
                </button>
                <button
                  type="button"
                  onClick={() => shiftMonth(1)}
                  className="rounded-xl border border-lavender-200 p-1.5 text-ink-600 hover:bg-lavender-100"
                  aria-label="Next month"
                >
                  <ChevronRight className="h-4 w-4" />
                </button>
              </div>
            </div>

            <div className="grid grid-cols-7 gap-1 text-center text-[11px] font-semibold uppercase tracking-wide text-ink-400 pb-2">
              {WEEKDAY_LABELS.map((day) => (
                <div key={day}>{day}</div>
              ))}
            </div>

            <div className="grid grid-cols-7 gap-1">
              {calendarCells.map((cell) => {
                if (!cell.day) {
                  return <div key={cell.key} className="min-h-[64px] sm:min-h-[78px] rounded-xl bg-lavender-50/40" />;
                }
                const isSelected = cell.isoDate === selectedDayIso;
                return (
                  <button
                    key={cell.key}
                    type="button"
                    onClick={() => setSelectedDayIso(cell.isoDate)}
                    className={`min-h-[64px] sm:min-h-[78px] rounded-xl border p-1.5 text-left transition-all flex flex-col justify-between ${
                      isSelected
                        ? 'border-brand-600 bg-lavender-100/80 ring-1 ring-brand-500/30'
                        : cell.isToday
                          ? 'border-brand-300 bg-brand-50/60'
                          : 'border-lavender-100 bg-white hover:border-brand-200 hover:bg-lavender-50/50'
                    }`}
                  >
                    <span
                      className={`inline-flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold ${
                        cell.isToday
                          ? 'bg-brand-700 text-white'
                          : isSelected
                            ? 'text-brand-800'
                            : 'text-ink-700'
                      }`}
                    >
                      {cell.day}
                    </span>

                    {cell.events.length > 0 && (
                      <div className="mt-1 space-y-0.5 overflow-hidden">
                        {cell.events.slice(0, 2).map((ev) => (
                          <div
                            key={`${cell.isoDate}-${ev.id}`}
                            className="truncate rounded bg-brand-100 px-1 py-0.5 text-[10px] font-medium text-brand-800"
                            title={ev.title}
                          >
                            {ev.title}
                          </div>
                        ))}
                        {cell.events.length > 2 && (
                          <div className="text-[10px] font-semibold text-brand-700 px-0.5">
                            +{cell.events.length - 2} more
                          </div>
                        )}
                      </div>
                    )}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Selected Day Panel */}
          <aside className="surface-card p-5 space-y-4">
            <div className="flex items-center justify-between gap-2 border-b border-lavender-100 pb-3">
              <div>
                <p className="text-xs font-medium text-ink-500">Selected day</p>
                <h3 className="text-base font-semibold text-ink-900">
                  {formatEventDate(selectedDayIso)}
                </h3>
              </div>
              <button
                type="button"
                onClick={() => openCreateModal(selectedDayIso)}
                className="btn-secondary px-3 py-1.5 text-xs"
              >
                <Plus className="h-3.5 w-3.5" />
                Add
              </button>
            </div>

            {selectedDayEvents.length === 0 ? (
              <div className="py-10 text-center">
                <p className="text-sm font-medium text-ink-700">No events on this day</p>
                <p className="mt-1 text-xs text-ink-500">
                  Click Add to save a birthday, appointment, or milestone for this date.
                </p>
              </div>
            ) : (
              <div className="space-y-3">
                {selectedDayEvents.map((ev) => {
                  const meta = getCategoryMeta(ev.category);
                  return (
                    <div key={ev.id} className="rounded-xl border border-lavender-200 bg-lavender-50/40 p-3.5 space-y-1.5">
                      <div className="flex items-start justify-between gap-2">
                        <p className="text-sm font-semibold text-ink-900">{ev.title}</p>
                        <div className="flex items-center gap-0.5 shrink-0">
                          <button
                            type="button"
                            onClick={() => openEditModal(ev)}
                            className="rounded-md p-1 text-ink-500 hover:bg-white hover:text-brand-800"
                            aria-label={`Edit ${ev.title}`}
                          >
                            <Pencil className="h-3.5 w-3.5" />
                          </button>
                          <button
                            type="button"
                            onClick={() => setDeleteTarget(ev)}
                            className="rounded-md p-1 text-ink-500 hover:bg-red-50 hover:text-red-700"
                            aria-label={`Delete ${ev.title}`}
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                          </button>
                        </div>
                      </div>
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold ${meta.badgeClass}`}>
                          {ev.categoryLabel || meta.label}
                        </span>
                        {ev.recurrenceType === 'YEARLY' && (
                          <span className="inline-flex items-center gap-1 rounded-full bg-white border border-brand-200 px-2 py-0.5 text-[10px] font-semibold text-brand-700">
                            <Repeat className="h-2.5 w-2.5" />
                            Yearly
                          </span>
                        )}
                      </div>
                      {ev.eventTime && (
                        <p className="text-xs text-ink-600 inline-flex items-center gap-1">
                          <Clock className="h-3 w-3 text-ink-400" />
                          {formatEventTime(ev.eventTime)}
                        </p>
                      )}
                      {ev.description && (
                        <p className="text-xs text-ink-600">{ev.description}</p>
                      )}
                      {ev.reminderOffsetDays !== null && ev.reminderOffsetDays !== undefined && (
                        <p className="text-[11px] text-ink-500 inline-flex items-center gap-1">
                          <Bell className="h-3 w-3 text-brand-600" />
                          Reminder offset: {formatReminderOffset(ev.reminderOffsetDays)}
                        </p>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </aside>
        </section>
      )}

      {/* Add / Edit Modal */}
      {editorOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-sm"
          role="dialog"
          aria-modal="true"
          aria-labelledby="event-modal-title"
        >
          <div className="w-full max-w-lg rounded-2xl border border-lavender-200 bg-white shadow-xl overflow-hidden">
            <div className="flex items-center justify-between border-b border-lavender-100 px-5 py-4">
              <h2 id="event-modal-title" className="text-lg font-semibold text-ink-900">
                {editingId ? 'Edit Event' : 'Add Important Day'}
              </h2>
              <button
                type="button"
                onClick={closeEditor}
                className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100"
                aria-label="Close modal"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <form onSubmit={handleSubmit} className="p-5 space-y-4 max-h-[80vh] overflow-y-auto">
              {formError && (
                <div className="flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 px-3.5 py-2.5 text-xs font-medium text-red-800">
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{formError}</span>
                </div>
              )}

              <div>
                <label htmlFor="event-title" className="block text-xs font-semibold text-ink-700 mb-1">
                  Title <span className="text-red-500">*</span>
                </label>
                <input
                  id="event-title"
                  type="text"
                  maxLength={180}
                  required
                  value={form.title}
                  onChange={(e) => setForm((p) => ({ ...p, title: e.target.value }))}
                  placeholder="e.g., Best friend's birthday"
                  className="input-field py-2 text-sm"
                />
              </div>

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                  <label htmlFor="event-category" className="block text-xs font-semibold text-ink-700 mb-1">
                    Category <span className="text-red-500">*</span>
                  </label>
                  <select
                    id="event-category"
                    value={form.category}
                    onChange={(e) => handleCategoryChange(e.target.value)}
                    className="input-field py-2 text-sm"
                  >
                    {EVENT_CATEGORIES.map((cat) => (
                      <option key={cat.value} value={cat.value}>{cat.label}</option>
                    ))}
                  </select>
                </div>

                <div>
                  <label htmlFor="event-recurrence" className="block text-xs font-semibold text-ink-700 mb-1">
                    Recurrence
                  </label>
                  <select
                    id="event-recurrence"
                    value={form.recurrenceType}
                    onChange={(e) => setForm((p) => ({ ...p, recurrenceType: e.target.value }))}
                    className="input-field py-2 text-sm"
                  >
                    <option value="NONE">One-time</option>
                    <option value="YEARLY">Yearly recurring</option>
                  </select>
                </div>
              </div>

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                  <label htmlFor="event-date" className="block text-xs font-semibold text-ink-700 mb-1">
                    Date <span className="text-red-500">*</span>
                  </label>
                  <input
                    id="event-date"
                    type="date"
                    required
                    value={form.eventDate}
                    onChange={(e) => setForm((p) => ({ ...p, eventDate: e.target.value }))}
                    className="input-field py-2 text-sm"
                  />
                </div>

                <div>
                  <label htmlFor="event-time" className="block text-xs font-semibold text-ink-700 mb-1">
                    Time <span className="font-normal text-ink-400">(optional)</span>
                  </label>
                  <input
                    id="event-time"
                    type="time"
                    value={form.eventTime}
                    onChange={(e) => setForm((p) => ({ ...p, eventTime: e.target.value }))}
                    className="input-field py-2 text-sm"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                  <label htmlFor="event-reminder-offset" className="block text-xs font-semibold text-ink-700 mb-1">
                    Reminder lead time
                  </label>
                  <select
                    id="event-reminder-offset"
                    value={form.reminderPreset}
                    onChange={(e) => {
                      const val = e.target.value;
                      setForm((p) => ({
                        ...p,
                        reminderPreset: val,
                        customOffsetDays:
                          val !== 'custom' && val !== '' ? val : p.customOffsetDays,
                      }));
                    }}
                    className="input-field py-2 text-sm"
                  >
                    {REMINDER_OFFSET_PRESETS.map((opt) => (
                      <option key={opt.value} value={opt.value}>{opt.label}</option>
                    ))}
                  </select>
                </div>

                {form.reminderPreset === 'custom' && (
                  <div>
                    <label htmlFor="event-custom-offset" className="block text-xs font-semibold text-ink-700 mb-1">
                      Custom days before (0–365)
                    </label>
                    <input
                      id="event-custom-offset"
                      type="number"
                      min={0}
                      max={365}
                      step={1}
                      value={form.customOffsetDays}
                      onChange={(e) => setForm((p) => ({ ...p, customOffsetDays: e.target.value }))}
                      className="input-field py-2 text-sm"
                    />
                  </div>
                )}
              </div>

              <div>
                <label htmlFor="event-description" className="block text-xs font-semibold text-ink-700 mb-1">
                  Description / Notes <span className="font-normal text-ink-400">(optional)</span>
                </label>
                <textarea
                  id="event-description"
                  rows={3}
                  maxLength={1000}
                  value={form.description}
                  onChange={(e) => setForm((p) => ({ ...p, description: e.target.value }))}
                  placeholder="Gift ideas, location, venue, or notes…"
                  className="input-field py-2 text-sm resize-none"
                />
              </div>

              <div className="flex items-center justify-end gap-2.5 border-t border-lavender-100 pt-4">
                <button type="button" onClick={closeEditor} disabled={saving} className="btn-secondary text-sm py-2">
                  Cancel
                </button>
                <button type="submit" disabled={saving} className="btn-primary text-sm py-2">
                  {saving ? 'Saving…' : editingId ? 'Save changes' : 'Save event'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Delete Confirmation Modal */}
      {deleteTarget && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-sm"
          role="dialog"
          aria-modal="true"
          aria-labelledby="delete-event-title"
        >
          <div className="w-full max-w-md rounded-2xl border border-lavender-200 bg-white p-6 shadow-xl space-y-4">
            <h2 id="delete-event-title" className="text-lg font-semibold text-ink-900">
              Delete this event?
            </h2>
            <p className="text-sm text-ink-600">
              Are you sure you want to remove <span className="font-semibold text-ink-900">{deleteTarget.title}</span>?
            </p>
            <div className="flex items-center justify-end gap-2.5 pt-2">
              <button
                type="button"
                onClick={() => setDeleteTarget(null)}
                disabled={deleting}
                className="btn-secondary text-sm py-2"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={confirmDelete}
                disabled={deleting}
                className="inline-flex items-center justify-center rounded-xl bg-red-600 px-4 py-2 text-sm font-semibold text-white hover:bg-red-700 disabled:opacity-60"
              >
                {deleting ? 'Deleting…' : 'Delete'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
