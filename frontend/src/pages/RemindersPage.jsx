import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  BellRing,
  Bell,
  Plus,
  RefreshCw,
  CheckCircle2,
  Clock,
  Pause,
  Play,
  Pencil,
  Trash2,
  Repeat,
  AlertCircle,
  Lock,
  X,
  AlarmClock,
  History,
  Info,
  CalendarClock,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';
import {
  RECURRENCE_OPTIONS,
  REMINDER_CATEGORIES,
  STATUS_BADGE_MAP,
  formatDateOnly,
  formatInstant,
  formatRecurrenceSummary,
  formatTimeShort,
  getReminderCategoryMeta,
} from '../utils/reminderUtils';

function getTodayIsoLocal() {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

const EMPTY_FORM = {
  title: '',
  message: '',
  category: 'GENERAL',
  recurrenceType: 'ONCE',
  recurrenceInterval: 1,
  startDate: getTodayIsoLocal(),
  endDate: '',
  dueTime: '09:00',
  timezone: 'Asia/Kolkata',
  followUpEnabled: true,
  followUpIntervalMinutes: 60,
  maxFollowUpAttempts: 3,
};

export function RemindersPage() {
  const { isAuthenticated, user } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();

  const userTimezone = user?.timezone || 'Asia/Kolkata';

  const [dashboard, setDashboard] = useState({ overdue: [], today: [], upcoming: [], followUps: [], activeScheduleCount: 0 });
  const [schedules, setSchedules] = useState([]);
  const [history, setHistory] = useState([]);
  const [pushStatus, setPushStatus] = useState(null);
  const [browserPerm, setBrowserPerm] = useState(
    typeof Notification !== 'undefined' ? Notification.permission : 'unsupported'
  );

  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [feedback, setFeedback] = useState(null);
  const [activeTab, setActiveTab] = useState('due'); // 'due' | 'schedules' | 'history'

  // Create / Edit modal
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState({ ...EMPTY_FORM, timezone: userTimezone });
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  // Snooze / Reschedule modal
  const [snoozeTarget, setSnoozeTarget] = useState(null); // occurrence
  const [snoozeMinutes, setSnoozeMinutes] = useState(60);
  const [snoozeCustomDt, setSnoozeCustomDt] = useState('');
  const [snoozeMode, setSnoozeMode] = useState('preset'); // 'preset' | 'custom'
  const [snoozing, setSnoozing] = useState(false);

  // Delete modal
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const showNotice = useCallback((type, text) => {
    setFeedback({ type, text });
  }, []);

  useEffect(() => {
    if (!feedback || feedback.type !== 'success') return undefined;
    const t = setTimeout(() => setFeedback(null), 4000);
    return () => clearTimeout(t);
  }, [feedback]);

  const loadAll = useCallback(async () => {
    if (!isAuthenticated) {
      setDashboard({ overdue: [], today: [], upcoming: [], followUps: [], activeScheduleCount: 0 });
      setSchedules([]);
      setHistory([]);
      return;
    }
    setLoading(true);
    setLoadError('');
    try {
      const [dashData, schedData, histData, pStatus] = await Promise.all([
        api.get('/reminders/dashboard'),
        api.get('/reminders'),
        api.get('/reminders/history'),
        api.get('/notifications/push/status').catch(() => null),
      ]);
      setDashboard(dashData || { overdue: [], today: [], upcoming: [], followUps: [], activeScheduleCount: 0 });
      setSchedules(Array.isArray(schedData) ? schedData : []);
      setHistory(Array.isArray(histData) ? histData : []);
      if (pStatus) setPushStatus(pStatus);
    } catch (err) {
      setLoadError(
        err.status === 401
          ? 'Your session has expired. Please sign in again to manage reminders.'
          : err.message || 'Could not load reminders.'
      );
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const openCreateModal = useCallback(() => {
    setEditingId(null);
    setForm({ ...EMPTY_FORM, startDate: getTodayIsoLocal(), timezone: userTimezone });
    setFormError('');
    setEditorOpen(true);
  }, [userTimezone]);

  const openEditModal = (r) => {
    setEditingId(r.id);
    setForm({
      title: r.title || '',
      message: r.message || '',
      category: r.category || 'GENERAL',
      recurrenceType: r.recurrenceType || 'ONCE',
      recurrenceInterval: r.recurrenceInterval || 1,
      startDate: r.startDate || getTodayIsoLocal(),
      endDate: r.endDate || '',
      dueTime: r.dueTime ? String(r.dueTime).slice(0, 5) : '09:00',
      timezone: r.timezone || userTimezone,
      followUpEnabled: Boolean(r.followUpEnabled),
      followUpIntervalMinutes: r.followUpIntervalMinutes || 60,
      maxFollowUpAttempts: r.maxFollowUpAttempts ?? 3,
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

  const handleSubmit = async (e) => {
    e.preventDefault();
    setFormError('');
    if (!form.title.trim()) {
      setFormError('Please enter a reminder title.');
      return;
    }
    if (!form.startDate) {
      setFormError('Please choose a start date.');
      return;
    }
    if (form.endDate && form.endDate < form.startDate) {
      setFormError('End date cannot be earlier than start date.');
      return;
    }

    const payload = {
      title: form.title.trim(),
      message: form.message.trim() || null,
      category: form.category,
      recurrenceType: form.recurrenceType,
      recurrenceInterval: form.recurrenceType === 'ONCE' ? 1 : Math.max(1, Number(form.recurrenceInterval) || 1),
      startDate: form.startDate,
      endDate: form.endDate || null,
      dueTime: form.dueTime ? `${form.dueTime}:00` : '09:00:00',
      timezone: form.timezone || 'Asia/Kolkata',
      followUpEnabled: Boolean(form.followUpEnabled),
      followUpIntervalMinutes: Math.max(5, Math.min(1440, Number(form.followUpIntervalMinutes) || 60)),
      maxFollowUpAttempts: Math.max(0, Math.min(10, Number(form.maxFollowUpAttempts) ?? 3)),
    };

    setSaving(true);
    try {
      if (editingId) {
        await api.put(`/reminders/${editingId}`, payload);
        showNotice('success', 'Reminder schedule updated.');
      } else {
        await api.post('/reminders', payload);
        showNotice('success', 'Reminder scheduled.');
      }
      setEditorOpen(false);
      await loadAll();
    } catch (err) {
      setFormError(err.message || 'Could not save reminder.');
    } finally {
      setSaving(false);
    }
  };

  const handleComplete = async (occ) => {
    try {
      await api.post(`/reminders/occurrences/${occ.id}/complete`, {});
      const extra = occ.recurrenceType !== 'ONCE' ? ' Next occurrence has been scheduled automatically.' : '';
      showNotice('success', `Marked "${occ.title}" complete.${extra}`);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not complete reminder.');
    }
  };

  const handleFollowUpReschedule = (occ) => {
    setSnoozeTarget(occ);
    setSnoozeMode('preset');
    setSnoozeMinutes(60);
    setSnoozeCustomDt('');
  };

  const handleSnoozeSubmit = async (e) => {
    e.preventDefault();
    if (!snoozeTarget) return;
    let body;
    if (snoozeMode === 'custom') {
      if (!snoozeCustomDt) {
        showNotice('error', 'Please select a future date and time.');
        return;
      }
      const iso = new Date(snoozeCustomDt).toISOString();
      body = { snoozeUntil: iso };
    } else {
      body = { minutes: Number(snoozeMinutes) };
    }

    setSnoozing(true);
    try {
      await api.post(`/reminders/occurrences/${snoozeTarget.id}/snooze`, body);
      showNotice('success', `Snoozed "${snoozeTarget.title}".`);
      setSnoozeTarget(null);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not snooze reminder.');
    } finally {
      setSnoozing(false);
    }
  };

  const handlePauseResume = async (r) => {
    try {
      if (r.status === 'PAUSED') {
        await api.post(`/reminders/${r.id}/resume`, {});
        showNotice('success', `Resumed "${r.title}".`);
      } else {
        await api.post(`/reminders/${r.id}/pause`, {});
        showNotice('success', `Paused "${r.title}".`);
      }
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not update reminder status.');
    }
  };

  const confirmDelete = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await api.del(`/reminders/${deleteTarget.id}`);
      showNotice('success', `Deleted "${deleteTarget.title}".`);
      setDeleteTarget(null);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not delete reminder.');
      setDeleteTarget(null);
    } finally {
      setDeleting(false);
    }
  };

  const handleEnableBrowserPermission = async () => {
    if (typeof Notification === 'undefined') {
      setBrowserPerm('unsupported');
      return;
    }
    try {
      const result = await Notification.requestPermission();
      setBrowserPerm(result);
      if (result === 'granted' && 'serviceWorker' in navigator) {
        await navigator.serviceWorker.register('/sw.js').catch(() => {});
        showNotice('success', 'Browser notification permission granted. Service Worker registered.');
      } else if (result === 'denied') {
        showNotice('error', 'Browser notifications are blocked. In-app notifications will still work.');
      }
    } catch {
      showNotice('error', 'Could not request browser notification permission.');
    }
  };

  const summary = useMemo(() => ({
    overdue: dashboard.overdue?.length || 0,
    today: dashboard.today?.length || 0,
    upcoming: dashboard.upcoming?.length || 0,
    active: dashboard.activeScheduleCount || 0,
  }), [dashboard]);

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <header className="flex items-center gap-3.5">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700">
            <BellRing className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Reminders</h1>
            <p className="text-sm text-ink-500">
              Persistent recurring reminders with independent occurrence tracking and smart follow-ups.
            </p>
          </div>
        </header>

        <section className="surface-card flex flex-col items-center justify-center px-6 py-14 text-center">
          <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-lavender-100 text-brand-700">
            <Lock className="h-5 w-5" />
          </div>
          <h2 className="text-base font-semibold text-ink-900">Sign in to manage your reminders</h2>
          <p className="mt-1.5 max-w-md text-sm text-ink-500">
            Your schedules are stored securely in MySQL and tracked even when you close the browser.
          </p>
          <div className="mt-5 flex gap-3">
            <Link to="/login" className="btn-primary">Sign in</Link>
            <Link to="/register" className="btn-secondary">Create free account</Link>
          </div>
        </section>
      </div>
    );
  }

  const renderOccurrenceCard = (occ, variant = 'default') => {
    const meta = getReminderCategoryMeta(occ.category);
    const badgeClass = STATUS_BADGE_MAP[occ.status] || STATUS_BADGE_MAP.PENDING;
    return (
      <article
        key={occ.id}
        className={`surface-card p-4 transition-all ${
          variant === 'overdue'
            ? 'border-rose-200 bg-rose-50/40'
            : variant === 'followup'
              ? 'border-brand-300 bg-lavender-50/60'
              : 'hover:border-brand-300'
        }`}
      >
        <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
          <div className="space-y-1.5 min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-sm font-semibold text-ink-900">{occ.title}</h3>
              <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold ${meta.badgeClass}`}>
                {occ.categoryLabel || meta.label}
              </span>
              <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold ${badgeClass}`}>
                {occ.status}
              </span>
              {occ.recurrenceType !== 'ONCE' && (
                <span className="inline-flex items-center gap-1 rounded-full border border-brand-200 bg-white px-2 py-0.5 text-[10px] font-semibold text-brand-700">
                  <Repeat className="h-2.5 w-2.5" />
                  {formatRecurrenceSummary(occ.recurrenceType, occ.recurrenceInterval)}
                </span>
              )}
            </div>

            {occ.message && <p className="text-xs text-ink-600">{occ.message}</p>}

            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink-500">
              <span className="inline-flex items-center gap-1 font-medium text-ink-700">
                <Clock className="h-3.5 w-3.5 text-brand-700" />
                {formatInstant(occ.effectiveDueAt, occ.timezone || userTimezone)}
              </span>
              <span className="text-ink-400">({occ.timezone || userTimezone})</span>
              {occ.followUpEnabled && (
                <span className="inline-flex items-center gap-1 text-ink-500">
                  <Bell className="h-3 w-3 text-brand-600" />
                  Follow-ups: {occ.followUpCount}/{occ.maxFollowUpAttempts}
                </span>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => handleComplete(occ)}
              className="inline-flex items-center gap-1.5 rounded-xl bg-brand-700 px-3 py-1.5 text-xs font-semibold text-white hover:bg-brand-800 transition-colors"
            >
              <CheckCircle2 className="h-3.5 w-3.5" />
              Done
            </button>
            <button
              type="button"
              onClick={() => handleFollowUpReschedule(occ)}
              className="inline-flex items-center gap-1.5 rounded-xl border border-lavender-200 bg-white px-3 py-1.5 text-xs font-semibold text-ink-700 hover:bg-lavender-100"
            >
              <AlarmClock className="h-3.5 w-3.5" />
              Snooze
            </button>
          </div>
        </div>
      </article>
    );
  };

  return (
    <div className="space-y-6 animate-fade-in">
      {/* Header */}
      <header className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-center gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700">
            <BellRing className="h-6 w-6" />
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <h1 className="text-2xl font-bold tracking-tight text-ink-900">Reminders</h1>
              <span className="badge-soft">{summary.active} active</span>
            </div>
            <p className="text-sm text-ink-500">
              Persistent recurring schedules backed by Spring Boot + MySQL ({userTimezone}).
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={loadAll}
            disabled={loading}
            className="btn-secondary px-3 py-2 text-sm"
            aria-label="Refresh reminders"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            <span className="hidden sm:inline">Refresh</span>
          </button>
          <button type="button" onClick={openCreateModal} className="btn-primary py-2 text-sm">
            <Plus className="h-4 w-4" />
            Add Reminder
          </button>
        </div>
      </header>

      {/* Summary Cards */}
      <section className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <div className="surface-card p-4">
          <p className="text-xs font-medium text-ink-500">Overdue</p>
          <p className={`mt-1 text-2xl font-bold ${summary.overdue > 0 ? 'text-rose-700' : 'text-ink-900'}`}>
            {summary.overdue}
          </p>
        </div>
        <div className="surface-card p-4">
          <p className="text-xs font-medium text-ink-500">Due Today</p>
          <p className="mt-1 text-2xl font-bold text-brand-800">{summary.today}</p>
        </div>
        <div className="surface-card p-4">
          <p className="text-xs font-medium text-ink-500">Upcoming</p>
          <p className="mt-1 text-2xl font-bold text-ink-900">{summary.upcoming}</p>
        </div>
        <div className="surface-card p-4">
          <p className="text-xs font-medium text-ink-500">Active Schedules</p>
          <p className="mt-1 text-2xl font-bold text-emerald-700">{summary.active}</p>
        </div>
      </section>

      {/* Honest Notification & Push Status Banner */}
      <div className="flex flex-col gap-3 rounded-2xl border border-lavender-200 bg-lavender-50/70 px-4 py-3 text-xs text-ink-600 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-start gap-2.5">
          <Info className="mt-0.5 h-4 w-4 shrink-0 text-brand-700" />
          <p>
            <span className="font-semibold text-ink-800">In-app notifications are live.</span>{' '}
            {pushStatus?.statusMessage ||
              'Browser Web Push requires VAPID keys configured on the server before background push delivery is enabled.'}
          </p>
        </div>
        {browserPerm !== 'granted' && browserPerm !== 'unsupported' && (
          <button
            type="button"
            onClick={handleEnableBrowserPermission}
            className="btn-secondary shrink-0 px-3 py-1.5 text-xs"
          >
            {browserPerm === 'denied' ? 'Notifications blocked' : 'Allow browser alerts'}
          </button>
        )}
      </div>

      {/* Feedback */}
      {feedback && (
        <div
          role="status"
          className={`flex items-center justify-between gap-3 rounded-xl border px-4 py-3 text-sm ${
            feedback.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-800'
          }`}
        >
          <div className="flex items-center gap-2">
            {feedback.type === 'success' ? <CheckCircle2 className="h-4 w-4" /> : <AlertCircle className="h-4 w-4" />}
            <span>{feedback.text}</span>
          </div>
          <button type="button" onClick={() => setFeedback(null)} className="rounded p-1 hover:bg-black/5">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {loadError && (
        <div className="surface-card border-rose-200 bg-rose-50/70 p-4 flex items-center justify-between gap-3 text-sm text-rose-800">
          <span>{loadError}</span>
          <button type="button" onClick={loadAll} className="btn-secondary text-xs py-1.5">Retry</button>
        </div>
      )}

      {/* Tabs */}
      <div className="inline-flex rounded-xl border border-lavender-200 bg-lavender-50 p-1" role="tablist">
        {[
          { id: 'due', label: 'Due & Upcoming', icon: CalendarClock },
          { id: 'schedules', label: `All Schedules (${schedules.length})`, icon: Repeat },
          { id: 'history', label: `History (${history.length})`, icon: History },
        ].map(({ id, label, icon: Icon }) => (
          <button
            key={id}
            type="button"
            role="tab"
            aria-selected={activeTab === id}
            onClick={() => setActiveTab(id)}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-2 text-xs font-semibold transition-colors ${
              activeTab === id ? 'bg-white text-brand-800 shadow-sm' : 'text-ink-600 hover:text-ink-900'
            }`}
          >
            <Icon className="h-3.5 w-3.5" />
            {label}
          </button>
        ))}
      </div>

      {loading && schedules.length === 0 ? (
        <div className="surface-card py-16 flex items-center justify-center">
          <LifeLoopLoader label="Loading your reminders…" />
        </div>
      ) : activeTab === 'due' ? (
        <div className="space-y-6">
          {/* Smart Follow-Ups */}
          {dashboard.followUps?.length > 0 && (
            <section className="space-y-2.5">
              <h2 className="text-sm font-semibold text-brand-800">
                Needs your confirmation ({dashboard.followUps.length})
              </h2>
              <p className="text-xs text-ink-500">
                Have you completed these tasks? Marking them Done stops further follow-ups automatically.
              </p>
              <div className="space-y-2.5">
                {dashboard.followUps.map((occ) => renderOccurrenceCard(occ, 'followup'))}
              </div>
            </section>
          )}

          {/* Overdue */}
          {dashboard.overdue?.length > 0 && (
            <section className="space-y-2.5">
              <h2 className="text-sm font-semibold text-rose-700">
                Overdue ({dashboard.overdue.length})
              </h2>
              <div className="space-y-2.5">
                {dashboard.overdue.map((occ) => renderOccurrenceCard(occ, 'overdue'))}
              </div>
            </section>
          )}

          {/* Today */}
          <section className="space-y-2.5">
            <h2 className="text-sm font-semibold text-ink-800">
              Today&apos;s reminders ({dashboard.today?.length || 0})
            </h2>
            {dashboard.today?.length > 0 ? (
              <div className="space-y-2.5">
                {dashboard.today.map((occ) => renderOccurrenceCard(occ))}
              </div>
            ) : (
              <div className="surface-card p-6 text-center text-sm text-ink-500">
                No reminders due for the rest of today.
              </div>
            )}
          </section>

          {/* Upcoming */}
          <section className="space-y-2.5">
            <h2 className="text-sm font-semibold text-ink-800">
              Upcoming ({dashboard.upcoming?.length || 0})
            </h2>
            {dashboard.upcoming?.length > 0 ? (
              <div className="space-y-2.5">
                {dashboard.upcoming.map((occ) => renderOccurrenceCard(occ))}
              </div>
            ) : (
              <div className="surface-card flex flex-col items-center p-10 text-center">
                <BellRing className="h-8 w-8 text-brand-300 mb-2" />
                <p className="text-sm font-medium text-ink-700">No upcoming reminders yet</p>
                <p className="mt-1 max-w-md text-xs text-ink-500">
                  Add a one-time or recurring reminder, or tell the AI Assistant: &ldquo;Remind me to pay my electricity bill on the 5th of every month.&rdquo;
                </p>
                <button type="button" onClick={openCreateModal} className="btn-primary mt-4 text-xs py-2">
                  <Plus className="h-3.5 w-3.5" />
                  Create reminder
                </button>
              </div>
            )}
          </section>
        </div>
      ) : activeTab === 'schedules' ? (
        schedules.length === 0 ? (
          <div className="surface-card p-12 text-center text-sm text-ink-500">
            No reminder schedules created yet.
          </div>
        ) : (
          <section className="space-y-3">
            {schedules.map((r) => {
              const meta = getReminderCategoryMeta(r.category);
              const sBadge = STATUS_BADGE_MAP[r.status] || STATUS_BADGE_MAP.ACTIVE;
              return (
                <article key={r.id} className="surface-card p-4 sm:p-5">
                  <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                    <div className="space-y-1.5 min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <h3 className="text-base font-semibold text-ink-900">{r.title}</h3>
                        <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[10px] font-semibold ${meta.badgeClass}`}>
                          {r.categoryLabel || meta.label}
                        </span>
                        <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-[10px] font-semibold ${sBadge}`}>
                          {r.status}
                        </span>
                      </div>
                      {r.message && <p className="text-sm text-ink-600">{r.message}</p>}
                      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink-500">
                        <span className="inline-flex items-center gap-1 font-medium text-brand-700">
                          <Repeat className="h-3.5 w-3.5" />
                          {formatRecurrenceSummary(r.recurrenceType, r.recurrenceInterval)}
                        </span>
                        <span>Starts {formatDateOnly(r.startDate)}</span>
                        {r.endDate && <span>Ends {formatDateOnly(r.endDate)}</span>}
                        <span>At {formatTimeShort(r.dueTime)} ({r.timezone})</span>
                        {r.nextDueAt && r.status === 'ACTIVE' && (
                          <span className="font-medium text-ink-700">
                            Next: {formatInstant(r.nextDueAt, r.timezone)}
                          </span>
                        )}
                      </div>
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0">
                      {r.status !== 'COMPLETED' && r.status !== 'CANCELLED' && (
                        <button
                          type="button"
                          onClick={() => handlePauseResume(r)}
                          className="btn-secondary px-2.5 py-1.5 text-xs"
                          title={r.status === 'PAUSED' ? 'Resume schedule' : 'Pause schedule'}
                        >
                          {r.status === 'PAUSED' ? <Play className="h-3.5 w-3.5" /> : <Pause className="h-3.5 w-3.5" />}
                          {r.status === 'PAUSED' ? 'Resume' : 'Pause'}
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => openEditModal(r)}
                        className="rounded-lg p-2 text-ink-500 hover:bg-lavender-100 hover:text-brand-800"
                        aria-label={`Edit ${r.title}`}
                      >
                        <Pencil className="h-4 w-4" />
                      </button>
                      <button
                        type="button"
                        onClick={() => setDeleteTarget(r)}
                        className="rounded-lg p-2 text-ink-500 hover:bg-rose-50 hover:text-rose-700"
                        aria-label={`Delete ${r.title}`}
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    </div>
                  </div>
                </article>
              );
            })}
          </section>
        )
      ) : history.length === 0 ? (
        <div className="surface-card p-12 text-center text-sm text-ink-500">
          Completed, missed, and cancelled reminder occurrences will appear here.
        </div>
      ) : (
        <section className="space-y-2.5">
          {history.map((occ) => (
            <div key={occ.id} className="surface-card p-4 flex flex-wrap items-center justify-between gap-2 text-xs">
              <div>
                <p className="text-sm font-semibold text-ink-900">{occ.title}</p>
                <p className="text-ink-500">
                  Scheduled for {formatDateOnly(occ.scheduledDate)} • {occ.categoryLabel}
                  {occ.completedAt ? ` • Completed ${formatInstant(occ.completedAt, occ.timezone)}` : ''}
                </p>
              </div>
              <span className={`rounded-full border px-2.5 py-0.5 text-[10px] font-semibold ${STATUS_BADGE_MAP[occ.status] || ''}`}>
                {occ.status}
              </span>
            </div>
          ))}
        </section>
      )}

      {/* Create / Edit Modal */}
      {editorOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-sm" role="dialog" aria-modal="true">
          <div className="w-full max-w-lg rounded-2xl border border-lavender-200 bg-white shadow-xl overflow-hidden">
            <div className="flex items-center justify-between border-b border-lavender-100 px-5 py-4">
              <h2 className="text-lg font-semibold text-ink-900">
                {editingId ? 'Edit Reminder' : 'Create Reminder'}
              </h2>
              <button type="button" onClick={() => !saving && setEditorOpen(false)} className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100">
                <X className="h-4 w-4" />
              </button>
            </div>

            <form onSubmit={handleSubmit} className="p-5 space-y-4 max-h-[80vh] overflow-y-auto">
              {formError && (
                <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs font-medium text-rose-800">
                  {formError}
                </div>
              )}

              <div>
                <label htmlFor="rem-title" className="block text-xs font-semibold text-ink-700 mb-1">
                  Title <span className="text-rose-500">*</span>
                </label>
                <input
                  id="rem-title"
                  type="text"
                  required
                  maxLength={180}
                  value={form.title}
                  onChange={(e) => setForm((p) => ({ ...p, title: e.target.value }))}
                  placeholder="e.g., Pay electricity bill"
                  className="input-field py-2 text-sm"
                />
              </div>

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                  <label htmlFor="rem-category" className="block text-xs font-semibold text-ink-700 mb-1">Category</label>
                  <select
                    id="rem-category"
                    value={form.category}
                    onChange={(e) => setForm((p) => ({ ...p, category: e.target.value }))}
                    className="input-field py-2 text-sm"
                  >
                    {REMINDER_CATEGORIES.map((c) => (
                      <option key={c.value} value={c.value}>{c.label}</option>
                    ))}
                  </select>
                </div>

                <div>
                  <label htmlFor="rem-recurrence" className="block text-xs font-semibold text-ink-700 mb-1">Recurrence</label>
                  <select
                    id="rem-recurrence"
                    value={form.recurrenceType}
                    onChange={(e) => setForm((p) => ({ ...p, recurrenceType: e.target.value }))}
                    className="input-field py-2 text-sm"
                  >
                    {RECURRENCE_OPTIONS.map((opt) => (
                      <option key={opt.value} value={opt.value}>{opt.label}</option>
                    ))}
                  </select>
                </div>
              </div>

              {form.recurrenceType !== 'ONCE' && (
                <div>
                  <label htmlFor="rem-interval" className="block text-xs font-semibold text-ink-700 mb-1">
                    Repeat every
                  </label>
                  <div className="flex items-center gap-2">
                    <input
                      id="rem-interval"
                      type="number"
                      min={1}
                      max={3650}
                      value={form.recurrenceInterval}
                      onChange={(e) => setForm((p) => ({ ...p, recurrenceInterval: e.target.value }))}
                      className="input-field w-24 py-2 text-sm"
                    />
                    <span className="text-xs text-ink-600">
                      {RECURRENCE_OPTIONS.find((o) => o.value === form.recurrenceType)?.unitLabel || 'period(s)'}
                    </span>
                  </div>
                </div>
              )}

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
                <div>
                  <label htmlFor="rem-start" className="block text-xs font-semibold text-ink-700 mb-1">
                    Start Date <span className="text-rose-500">*</span>
                  </label>
                  <input
                    id="rem-start"
                    type="date"
                    required
                    value={form.startDate}
                    onChange={(e) => setForm((p) => ({ ...p, startDate: e.target.value }))}
                    className="input-field py-2 text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="rem-time" className="block text-xs font-semibold text-ink-700 mb-1">Due Time</label>
                  <input
                    id="rem-time"
                    type="time"
                    value={form.dueTime}
                    onChange={(e) => setForm((p) => ({ ...p, dueTime: e.target.value }))}
                    className="input-field py-2 text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="rem-end" className="block text-xs font-semibold text-ink-700 mb-1">End Date (opt.)</label>
                  <input
                    id="rem-end"
                    type="date"
                    value={form.endDate}
                    onChange={(e) => setForm((p) => ({ ...p, endDate: e.target.value }))}
                    className="input-field py-2 text-sm"
                  />
                </div>
              </div>

              <div>
                <label htmlFor="rem-tz" className="block text-xs font-semibold text-ink-700 mb-1">Timezone</label>
                <input
                  id="rem-tz"
                  type="text"
                  value={form.timezone}
                  onChange={(e) => setForm((p) => ({ ...p, timezone: e.target.value }))}
                  placeholder="Asia/Kolkata"
                  className="input-field py-2 text-sm"
                />
              </div>

              <div className="rounded-xl border border-lavender-200 bg-lavender-50/50 p-3.5 space-y-3">
                <label className="flex cursor-pointer items-center gap-2 text-xs font-semibold text-ink-800">
                  <input
                    type="checkbox"
                    checked={form.followUpEnabled}
                    onChange={(e) => setForm((p) => ({ ...p, followUpEnabled: e.target.checked }))}
                    className="h-4 w-4 rounded border-lavender-300 text-brand-700"
                  />
                  Enable smart follow-ups until marked Done
                </label>

                {form.followUpEnabled && (
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label htmlFor="rem-fu-int" className="block text-[11px] font-medium text-ink-600 mb-1">
                        Follow-up interval (mins)
                      </label>
                      <input
                        id="rem-fu-int"
                        type="number"
                        min={5}
                        max={1440}
                        value={form.followUpIntervalMinutes}
                        onChange={(e) => setForm((p) => ({ ...p, followUpIntervalMinutes: e.target.value }))}
                        className="input-field py-1.5 text-xs"
                      />
                    </div>
                    <div>
                      <label htmlFor="rem-fu-max" className="block text-[11px] font-medium text-ink-600 mb-1">
                        Max attempts
                      </label>
                      <input
                        id="rem-fu-max"
                        type="number"
                        min={0}
                        max={10}
                        value={form.maxFollowUpAttempts}
                        onChange={(e) => setForm((p) => ({ ...p, maxFollowUpAttempts: e.target.value }))}
                        className="input-field py-1.5 text-xs"
                      />
                    </div>
                  </div>
                )}
              </div>

              <div>
                <label htmlFor="rem-message" className="block text-xs font-semibold text-ink-700 mb-1">
                  Custom message <span className="font-normal text-ink-400">(optional)</span>
                </label>
                <textarea
                  id="rem-message"
                  rows={2}
                  maxLength={1000}
                  value={form.message}
                  onChange={(e) => setForm((p) => ({ ...p, message: e.target.value }))}
                  placeholder="Optional details shown when the reminder fires…"
                  className="input-field py-2 text-sm resize-none"
                />
              </div>

              <div className="flex justify-end gap-2 border-t border-lavender-100 pt-4">
                <button type="button" onClick={() => setEditorOpen(false)} disabled={saving} className="btn-secondary text-sm py-2">
                  Cancel
                </button>
                <button type="submit" disabled={saving} className="btn-primary text-sm py-2">
                  {saving ? 'Saving…' : editingId ? 'Save changes' : 'Create reminder'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Snooze Modal */}
      {snoozeTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-sm" role="dialog" aria-modal="true">
          <form onSubmit={handleSnoozeSubmit} className="w-full max-w-md rounded-2xl border border-lavender-200 bg-white p-6 shadow-xl space-y-4">
            <h2 className="text-base font-semibold text-ink-900">Snooze / Reschedule</h2>
            <p className="text-xs text-ink-500">
              Rescheduling <span className="font-semibold text-ink-800">{snoozeTarget.title}</span>
            </p>

            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setSnoozeMode('preset')}
                className={`flex-1 rounded-xl border py-2 text-xs font-semibold ${snoozeMode === 'preset' ? 'border-brand-600 bg-lavender-50 text-brand-800' : 'border-lavender-200 text-ink-600'}`}
              >
                Quick snooze
              </button>
              <button
                type="button"
                onClick={() => setSnoozeMode('custom')}
                className={`flex-1 rounded-xl border py-2 text-xs font-semibold ${snoozeMode === 'custom' ? 'border-brand-600 bg-lavender-50 text-brand-800' : 'border-lavender-200 text-ink-600'}`}
              >
                Pick date &amp; time
              </button>
            </div>

            {snoozeMode === 'preset' ? (
              <div className="grid grid-cols-2 gap-2">
                {[
                  { mins: 15, label: '15 minutes' },
                  { mins: 60, label: '1 hour' },
                  { mins: 180, label: '3 hours' },
                  { mins: 1440, label: 'Tomorrow (24h)' },
                ].map((opt) => (
                  <button
                    key={opt.mins}
                    type="button"
                    onClick={() => setSnoozeMinutes(opt.mins)}
                    className={`rounded-xl border py-2.5 text-xs font-semibold ${
                      snoozeMinutes === opt.mins ? 'border-brand-600 bg-brand-700 text-white' : 'border-lavender-200 bg-white text-ink-700 hover:bg-lavender-50'
                    }`}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            ) : (
              <input
                type="datetime-local"
                required
                value={snoozeCustomDt}
                onChange={(e) => setSnoozeCustomDt(e.target.value)}
                className="input-field py-2 text-sm"
              />
            )}

            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setSnoozeTarget(null)} className="btn-secondary text-xs py-2">Cancel</button>
              <button type="submit" disabled={snoozing} className="btn-primary text-xs py-2">
                {snoozing ? 'Saving…' : 'Snooze'}
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Delete Confirmation */}
      {deleteTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-sm" role="dialog" aria-modal="true">
          <div className="w-full max-w-md rounded-2xl border border-lavender-200 bg-white p-6 shadow-xl space-y-4">
            <h2 className="text-lg font-semibold text-ink-900">Delete reminder schedule?</h2>
            <p className="text-sm text-ink-600">
              Delete <span className="font-semibold text-ink-900">{deleteTarget.title}</span> and cancel its remaining pending occurrences?
            </p>
            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setDeleteTarget(null)} className="btn-secondary text-sm py-2">Cancel</button>
              <button
                type="button"
                onClick={confirmDelete}
                disabled={deleting}
                className="rounded-xl bg-rose-600 px-4 py-2 text-sm font-semibold text-white hover:bg-rose-700 disabled:opacity-60"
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
