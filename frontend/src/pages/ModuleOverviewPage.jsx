import React from 'react';
import { Link } from 'react-router-dom';
import { ShieldCheck, ArrowLeft } from 'lucide-react';

/**
 * Clean, honest shell for modules wired in Phases 3–6.
 * Shows exact planned capabilities without fake data or non-functional buttons.
 */
export function ModuleOverviewPage({ icon: Icon, title, subtitle, phase, capabilities, securityNote }) {
  return (
    <div className="space-y-6 animate-fade-in">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Icon className="h-6 w-6" />
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2.5">
              <h1 className="text-2xl font-bold tracking-tight text-ink-900">{title}</h1>
              <span className="badge-soft">{phase}</span>
            </div>
            <p className="mt-1 text-sm text-ink-500">{subtitle}</p>
          </div>
        </div>

        <Link to="/" className="btn-ghost self-start text-xs">
          <ArrowLeft className="h-4 w-4" />
          Back to Home
        </Link>
      </div>

      <div className="surface-card p-6 sm:p-8 space-y-5">
        <div className="rounded-xl bg-lavender-50 border border-lavender-200/80 px-4 py-3 text-sm text-ink-700">
          This module connects to the Spring Boot + MySQL backend in <strong>{phase}</strong>. No sample or placeholder user records are displayed here.
        </div>

        <div>
          <h2 className="text-sm font-semibold text-ink-900 mb-3">Included capabilities</h2>
          <ul className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
            {capabilities.map((item) => (
              <li
                key={item}
                className="flex items-center gap-2.5 rounded-xl border border-lavender-100 bg-white px-3.5 py-2.5 text-sm text-ink-700"
              >
                <span className="h-2 w-2 rounded-full bg-brand-500 shrink-0" />
                {item}
              </li>
            ))}
          </ul>
        </div>

        {securityNote && (
          <div className="flex items-start gap-2.5 border-t border-lavender-100 pt-4 text-xs text-ink-500">
            <ShieldCheck className="h-4 w-4 text-brand-700 shrink-0 mt-0.5" />
            <span>{securityNote}</span>
          </div>
        )}
      </div>
    </div>
  );
}
