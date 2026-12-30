import React, { useCallback, useEffect, useState } from 'react';
import {
  Bell,
  BellOff,
  BellRing,
  CheckCircle2,
  AlertCircle,
  RefreshCw,
  Send,
  Trash2,
  Moon,
  ShieldCheck,
  Smartphone,
  Info,
} from 'lucide-react';
import { api } from '../../services/api';
import { useAuth } from '../../context/AuthContext';
import {
  getCurrentPushSubscription,
  getNotificationPermission,
  isPushSupported,
  subscribeBrowserPush,
  unsubscribeBrowserPush,
} from '../../services/pushService';

const DEFAULT_PREFS = {
  inAppEnabled: true,
  pushEnabled: true,
  reminderPushEnabled: true,
  importantDayPushEnabled: true,
  quietHoursEnabled: false,
  quietHoursStart: '22:00',
  quietHoursEnd: '07:00',
  timezone: 'Asia/Kolkata',
};

function normalizeTime(value, fallback) {
  if (!value) return fallback;
  return String(value).slice(0, 5);
}

export function PushNotificationSettingsPanel() {
  const { isAuthenticated, user } = useAuth();
  const [pushStatus, setPushStatus] = useState(null);
  const [prefs, setPrefs] = useState({ ...DEFAULT_PREFS, timezone: user?.timezone || 'Asia/Kolkata' });
  const [currentlyQuiet, setCurrentlyQuiet] = useState(false);
  const [permission, setPermission] = useState(getNotificationPermission());
  const [hasLocalSub, setHasLocalSub] = useState(false);

  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [savingPrefs, setSavingPrefs] = useState(false);
  const [testingPush, setTestingPush] = useState(false);
  const [feedback, setFeedback] = useState(null);

  const pushSupported = isPushSupported();

  const loadAll = useCallback(async () => {
    if (!isAuthenticated) return;
    setLoading(true);
    try {
      const [statusData, prefData, localSub] = await Promise.all([
        api.get('/notifications/push/status'),
        api.get('/notifications/preferences'),
        getCurrentPushSubscription().catch(() => null),
      ]);
      setPushStatus(statusData);
      setHasLocalSub(Boolean(localSub));
      setPermission(getNotificationPermission());
      if (prefData) {
        setPrefs({
          inAppEnabled: Boolean(prefData.inAppEnabled),
          pushEnabled: Boolean(prefData.pushEnabled),
          reminderPushEnabled: Boolean(prefData.reminderPushEnabled),
          importantDayPushEnabled: Boolean(prefData.importantDayPushEnabled),
          quietHoursEnabled: Boolean(prefData.quietHoursEnabled),
          quietHoursStart: normalizeTime(prefData.quietHoursStart, '22:00'),
          quietHoursEnd: normalizeTime(prefData.quietHoursEnd, '07:00'),
          timezone: prefData.timezone || 'Asia/Kolkata',
        });
        setCurrentlyQuiet(Boolean(prefData.currentlyInQuietHours));
      }
    } catch (err) {
      setFeedback({ type: 'error', text: err.message || 'Could not load notification settings.' });
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const handleEnablePush = async (forceRenew = false) => {
    setBusy(true);
    setFeedback(null);
    try {
      if (!pushStatus?.vapidConfigured || !pushStatus?.vapidPublicKey) {
        throw new Error('Server VAPID keys are not configured yet.');
      }
      const updated = await subscribeBrowserPush(pushStatus.vapidPublicKey, { forceRenew });
      setPushStatus(updated);
      setHasLocalSub(true);
      setPermission(getNotificationPermission());
      setFeedback({
        type: 'success',
        text: forceRenew
          ? 'Push subscription renewed successfully for this device.'
          : 'Push notifications enabled! Reminders can now arrive even when the tab is closed.',
      });
    } catch (err) {
      setPermission(getNotificationPermission());
      setFeedback({ type: 'error', text: err.message || 'Could not enable push notifications.' });
    } finally {
      setBusy(false);
    }
  };

  const handleDisablePush = async () => {
    setBusy(true);
    setFeedback(null);
    try {
      await unsubscribeBrowserPush();
      setHasLocalSub(false);
      await loadAll();
      setFeedback({ type: 'success', text: 'Unsubscribed this device from Web Push notifications.' });
    } catch (err) {
      setFeedback({ type: 'error', text: err.message || 'Could not unsubscribe this device.' });
    } finally {
      setBusy(false);
    }
  };

  const handleRemoveDevice = async (subId) => {
    setBusy(true);
    setFeedback(null);
    try {
      await api.delete(`/notifications/push/subscriptions/${subId}`);
      await loadAll();
      setFeedback({ type: 'success', text: 'Removed device push subscription.' });
    } catch (err) {
      setFeedback({ type: 'error', text: err.message || 'Could not remove subscription.' });
    } finally {
      setBusy(false);
    }
  };

  const handleTestPush = async () => {
    setTestingPush(true);
    setFeedback(null);
    try {
      const res = await api.post('/notifications/push/test', {});
      setFeedback({
        type: res.delivered ? 'success' : 'error',
        text: res.statusMessage || (res.delivered ? 'Test notification sent!' : 'Push delivery failed.'),
      });
      await loadAll();
    } catch (err) {
      setFeedback({ type: 'error', text: err.message || 'Failed to send test push.' });
    } finally {
      setTestingPush(false);
    }
  };

  const handleSavePrefs = async (e) => {
    e.preventDefault();
    setSavingPrefs(true);
    setFeedback(null);
    try {
      const saved = await api.put('/notifications/preferences', {
        ...prefs,
        quietHoursStart: `${prefs.quietHoursStart}:00`,
        quietHoursEnd: `${prefs.quietHoursEnd}:00`,
      });
      setCurrentlyQuiet(Boolean(saved.currentlyInQuietHours));
      setFeedback({ type: 'success', text: 'Notification preferences and quiet hours saved.' });
    } catch (err) {
      setFeedback({ type: 'error', text: err.message || 'Could not save preferences.' });
    } finally {
      setSavingPrefs(false);
    }
  };

  if (!isAuthenticated) {
    return (
      <p className="text-xs text-ink-500">
        Sign in to manage Web Push subscriptions, quiet hours, and reminder notifications.
      </p>
    );
  }

  return (
    <div className="space-y-5">
      {feedback && (
        <div
          role={feedback.type === 'error' ? 'alert' : 'status'}
          className={`flex items-start gap-2.5 rounded-xl border px-3.5 py-2.5 text-xs ${
            feedback.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          {feedback.type === 'success' ? (
            <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" />
          ) : (
            <AlertCircle className="h-4 w-4 shrink-0 mt-0.5" />
          )}
          <span>{feedback.text}</span>
        </div>
      )}

      {/* Push Status & Controls */}
      <div className="rounded-xl border border-lavender-200 bg-white p-4 space-y-3.5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              {hasLocalSub ? (
                <BellRing className="h-4 w-4 text-emerald-600" />
              ) : (
                <Bell className="h-4 w-4 text-brand-700" />
              )}
              <p className="text-sm font-semibold text-ink-900">Browser Web Push</p>
              <span
                className={`rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
                  permission === 'granted' && hasLocalSub
                    ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                    : permission === 'denied'
                    ? 'border-rose-200 bg-rose-50 text-rose-700'
                    : 'border-lavender-200 bg-lavender-50 text-ink-600'
                }`}
              >
                {permission === 'granted' && hasLocalSub
                  ? 'Active on this device'
                  : `Permission: ${permission}`}
              </span>
              {currentlyQuiet && (
                <span className="inline-flex items-center gap-1 rounded-full border border-indigo-200 bg-indigo-50 px-2 py-0.5 text-[10px] font-semibold text-indigo-700">
                  <Moon className="h-3 w-3" />
                  Quiet hours active
                </span>
              )}
            </div>
            <p className="mt-1 text-xs text-ink-500">
              {pushStatus?.statusMessage || 'Checking server VAPID configuration…'}
            </p>
          </div>

          <button
            type="button"
            onClick={loadAll}
            disabled={loading}
            className="btn-ghost p-2"
            aria-label="Refresh push status"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {!hasLocalSub ? (
            <button
              type="button"
              onClick={() => handleEnablePush(false)}
              disabled={busy || !pushSupported || !pushStatus?.vapidConfigured || permission === 'denied'}
              className="btn-primary py-2 px-3.5 text-xs"
            >
              <Bell className="h-3.5 w-3.5" />
              {busy ? 'Enabling…' : 'Enable Push Notifications'}
            </button>
          ) : (
            <>
              <button
                type="button"
                onClick={handleTestPush}
                disabled={testingPush || busy}
                className="btn-primary py-2 px-3.5 text-xs"
              >
                <Send className="h-3.5 w-3.5" />
                {testingPush ? 'Sending…' : 'Send Test Notification'}
              </button>
              <button
                type="button"
                onClick={() => handleEnablePush(true)}
                disabled={busy}
                className="btn-secondary py-2 px-3.5 text-xs"
              >
                <RefreshCw className="h-3.5 w-3.5" />
                Renew
              </button>
              <button
                type="button"
                onClick={handleDisablePush}
                disabled={busy}
                className="btn-secondary py-2 px-3.5 text-xs text-rose-600 hover:bg-rose-50"
              >
                <BellOff className="h-3.5 w-3.5" />
                Unsubscribe
              </button>
            </>
          )}
        </div>

        {!pushSupported && (
          <p className="text-[11px] text-amber-700">
            This browser does not support Web Push. Use Chrome or Edge on desktop/Android (or install to Home Screen on iOS 16.4+).
          </p>
        )}

        {/* Active Subscriptions List */}
        {pushStatus?.subscriptions?.length > 0 && (
          <div className="border-t border-lavender-100 pt-3 space-y-2">
            <p className="text-[11px] font-semibold text-ink-700">
              Active devices ({pushStatus.subscriptions.length})
            </p>
            <ul className="space-y-1.5">
              {pushStatus.subscriptions.map((sub) => (
                <li
                  key={sub.id}
                  className="flex items-center justify-between gap-2 rounded-lg border border-lavender-100 bg-lavender-50/50 px-3 py-2 text-xs"
                >
                  <div className="flex items-center gap-2 min-w-0">
                    <Smartphone className="h-3.5 w-3.5 text-brand-700 shrink-0" />
                    <div className="min-w-0">
                      <p className="font-medium text-ink-800 truncate">{sub.endpointHost}</p>
                      <p className="text-[10px] text-ink-500 truncate">
                        {sub.userAgent ? sub.userAgent.slice(0, 60) : 'Browser device'}
                        {sub.failureCount > 0 ? ` • ${sub.failureCount} failed attempt(s)` : ''}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => handleRemoveDevice(sub.id)}
                    disabled={busy}
                    className="rounded-lg p-1.5 text-ink-400 hover:bg-rose-50 hover:text-rose-600"
                    aria-label="Remove device subscription"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>

      {/* Preferences & Quiet Hours */}
      <form onSubmit={handleSavePrefs} className="rounded-xl border border-lavender-200 bg-white p-4 space-y-4">
        <h3 className="text-sm font-semibold text-ink-900">Delivery preferences &amp; quiet hours</h3>

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          {[
            ['inAppEnabled', 'In-app notification bell'],
            ['pushEnabled', 'Enable Web Push globally'],
            ['reminderPushEnabled', 'Reminder & follow-up pushes'],
            ['importantDayPushEnabled', 'Important Days pushes'],
          ].map(([key, label]) => (
            <label
              key={key}
              className="flex items-center justify-between gap-2 rounded-lg border border-lavender-100 bg-lavender-50/40 px-3 py-2.5 text-xs font-medium text-ink-800 cursor-pointer"
            >
              <span>{label}</span>
              <input
                type="checkbox"
                checked={Boolean(prefs[key])}
                onChange={(e) => setPrefs((p) => ({ ...p, [key]: e.target.checked }))}
                className="h-4 w-4 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
              />
            </label>
          ))}
        </div>

        <div className="border-t border-lavender-100 pt-3.5 space-y-3">
          <label className="flex items-center justify-between gap-2 cursor-pointer">
            <div className="flex items-center gap-2">
              <Moon className="h-4 w-4 text-brand-700" />
              <span className="text-xs font-semibold text-ink-900">Quiet hours (pause push alerts)</span>
            </div>
            <input
              type="checkbox"
              checked={prefs.quietHoursEnabled}
              onChange={(e) => setPrefs((p) => ({ ...p, quietHoursEnabled: e.target.checked }))}
              className="h-4 w-4 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
            />
          </label>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div>
              <label className="block text-[11px] font-medium text-ink-600 mb-1">Start time</label>
              <input
                type="time"
                value={prefs.quietHoursStart}
                onChange={(e) => setPrefs((p) => ({ ...p, quietHoursStart: e.target.value }))}
                disabled={!prefs.quietHoursEnabled}
                className="input-field py-1.5 text-xs disabled:opacity-50"
              />
            </div>
            <div>
              <label className="block text-[11px] font-medium text-ink-600 mb-1">End time</label>
              <input
                type="time"
                value={prefs.quietHoursEnd}
                onChange={(e) => setPrefs((p) => ({ ...p, quietHoursEnd: e.target.value }))}
                disabled={!prefs.quietHoursEnabled}
                className="input-field py-1.5 text-xs disabled:opacity-50"
              />
            </div>
            <div>
              <label className="block text-[11px] font-medium text-ink-600 mb-1">Timezone</label>
              <input
                type="text"
                value={prefs.timezone}
                onChange={(e) => setPrefs((p) => ({ ...p, timezone: e.target.value }))}
                placeholder="Asia/Kolkata"
                className="input-field py-1.5 text-xs"
              />
            </div>
          </div>
          <p className="text-[11px] text-ink-500">
            In-app notifications still save during quiet hours so you never miss a reminder; only device push alerts are silenced.
          </p>
        </div>

        <div className="flex justify-end">
          <button type="submit" disabled={savingPrefs} className="btn-primary py-2 px-4 text-xs">
            {savingPrefs ? 'Saving…' : 'Save preferences'}
          </button>
        </div>
      </form>

      {/* Honest Security & Hosting Disclosure */}
      <div className="space-y-2 rounded-xl border border-lavender-200 bg-lavender-50/60 p-3.5 text-[11px] leading-relaxed text-ink-600">
        <div className="flex items-start gap-2">
          <ShieldCheck className="h-4 w-4 text-brand-700 shrink-0 mt-0.5" />
          <p>
            <strong>Encrypted &amp; private:</strong> Payloads use RFC 8291 (aes128gcm) encryption and RFC 8292 VAPID signing. The VAPID private key never leaves the backend, and passwords or document contents are never sent in push alerts.
          </p>
        </div>
        <div className="flex items-start gap-2">
          <Info className="h-4 w-4 text-brand-700 shrink-0 mt-0.5" />
          <p>
            <strong>Closed-browser delivery requirement:</strong> Real push delivery requires HTTPS (or <code>localhost</code> for local testing) and a continuously running backend scheduler so reminders fire even when LIFELOOP is closed.
          </p>
        </div>
      </div>
    </div>
  );
}
