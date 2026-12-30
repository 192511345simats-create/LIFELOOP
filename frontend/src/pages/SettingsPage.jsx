import React from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft, Settings, ShieldCheck } from 'lucide-react';
import { VoiceSettingsPanel } from '../components/voice/VoiceSettingsPanel';
import { PushNotificationSettingsPanel } from '../components/notifications/PushNotificationSettingsPanel';

export function SettingsPage() {
  return (
    <div className="space-y-6 animate-fade-in">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Settings className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Settings</h1>
            <p className="mt-1 text-sm text-ink-500">
              Manage your voice wake assistant, language preferences, notifications, and account security.
            </p>
          </div>
        </div>

        <Link to="/" className="btn-ghost self-start text-xs">
          <ArrowLeft className="h-4 w-4" />
          Back to Home
        </Link>
      </div>

      {/* Live Voice Assistant Settings */}
      <section className="surface-card p-5 sm:p-6 space-y-4">
        <div className="border-b border-lavender-100 pb-3">
          <h2 className="text-base font-semibold text-ink-900">
            Hey LIFELOOP — Voice Wake Assistant
          </h2>
          <p className="mt-0.5 text-xs text-ink-500">
            Explicit opt-in, browser-local wake detection with no audio uploaded to LIFELOOP servers.
          </p>
        </div>
        <VoiceSettingsPanel />
      </section>

      {/* Live Web Push & Quiet Hours Settings */}
      <section className="surface-card p-5 sm:p-6 space-y-4">
        <div className="border-b border-lavender-100 pb-3">
          <h2 className="text-base font-semibold text-ink-900">
            PWA &amp; Web Push Notifications
          </h2>
          <p className="mt-0.5 text-xs text-ink-500">
            Standards-compliant VAPID + RFC 8291 push notifications, device subscriptions, and quiet hours.
          </p>
        </div>
        <PushNotificationSettingsPanel />
      </section>

      {/* Upcoming Settings Sections */}
      <section className="surface-card p-5 sm:p-6 space-y-3">
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="text-base font-semibold text-ink-900">Account &amp; Collaboration</h2>
          <span className="badge-soft">Phase 6</span>
        </div>
        <ul className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          {[
            'Profile & account management',
            'Active sessions & password changes',
            'Family household sharing & permissions',
            'Custom theme preferences',
          ].map((item) => (
            <li
              key={item}
              className="flex items-center gap-2.5 rounded-xl border border-lavender-100 bg-white px-3.5 py-2.5 text-sm text-ink-700"
            >
              <span className="h-2 w-2 rounded-full bg-brand-400 shrink-0" />
              {item}
            </li>
          ))}
        </ul>
        <div className="flex items-start gap-2 border-t border-lavender-100 pt-3 text-xs text-ink-500">
          <ShieldCheck className="h-4 w-4 text-brand-700 shrink-0 mt-0.5" />
          <span>Voice preferences are stored locally in your browser without audio recordings or secrets.</span>
        </div>
      </section>
    </div>
  );
}
