import React, { useId } from 'react';

/**
 * LIFELOOP original SVG infinity emblem.
 * Uses unique gradient IDs per instance to avoid SVG collisions across the DOM.
 */
export function LifeLoopMark({ size = 36, variant = 'tile', className = '' }) {
  const uid = useId().replace(/:/g, '');

  if (variant === 'plain') {
    return (
      <svg
        width={size}
        height={Math.round(size * 0.67)}
        viewBox="0 0 96 64"
        fill="none"
        className={className}
        aria-hidden="true"
      >
        <defs>
          <linearGradient id={`p1-${uid}`} x1="8" y1="12" x2="88" y2="52" gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor="#4C1D95" />
            <stop offset="48%" stopColor="#7C3AED" />
            <stop offset="100%" stopColor="#A78BFA" />
          </linearGradient>
          <linearGradient id={`p2-${uid}`} x1="48" y1="12" x2="88" y2="52" gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor="#6D28D9" />
            <stop offset="100%" stopColor="#C4B5FD" />
          </linearGradient>
        </defs>
        <path
          d="M48 32C41.2 21.8 34.4 15.5 26.2 15.5C16.8 15.5 10.5 22.8 10.5 32C10.5 41.2 16.8 48.5 26.2 48.5C34.4 48.5 41.2 42.2 48 32Z"
          stroke={`url(#p1-${uid})`}
          strokeWidth="9"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <path
          d="M48 32C54.8 21.8 61.6 15.5 69.8 15.5C79.2 15.5 85.5 22.8 85.5 32C85.5 41.2 79.2 48.5 69.8 48.5C61.6 48.5 54.8 42.2 48 32Z"
          stroke={`url(#p2-${uid})`}
          strokeWidth="9"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <path
          d="M43.8 26.1C45.3 28 46.7 30 48 32C49.3 34 50.7 36 52.2 37.9"
          stroke={`url(#p1-${uid})`}
          strokeWidth="9"
          strokeLinecap="round"
        />
      </svg>
    );
  }

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 64 64"
      fill="none"
      className={className}
      aria-hidden="true"
    >
      <defs>
        <linearGradient id={`tile-${uid}`} x1="0" y1="0" x2="64" y2="64" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#5B21B6" />
          <stop offset="55%" stopColor="#7C3AED" />
          <stop offset="100%" stopColor="#8B5CF6" />
        </linearGradient>
        <linearGradient id={`stroke-${uid}`} x1="12" y1="20" x2="52" y2="44" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#FFFFFF" />
          <stop offset="100%" stopColor="#EDE9FE" />
        </linearGradient>
      </defs>
      <rect width="64" height="64" rx="16" fill={`url(#tile-${uid})`} />
      <path
        d="M32 32C27.2 25.4 22.8 21.5 18 21.5C12.7 21.5 9.5 26 9.5 32C9.5 38 12.7 42.5 18 42.5C22.8 42.5 27.2 38.6 32 32C36.8 25.4 41.2 21.5 46 21.5C51.3 21.5 54.5 26 54.5 32C54.5 38 51.3 42.5 46 42.5C41.2 42.5 36.8 38.6 32 32Z"
        stroke={`url(#stroke-${uid})`}
        strokeWidth="6.4"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <circle cx="46" cy="32" r="2.5" fill="#DDD6FE" />
    </svg>
  );
}

export function LifeLoopLogo({ collapsed = false, showTagline = false, size = 36, className = '' }) {
  return (
    <div className={`inline-flex items-center gap-2.5 select-none ${className}`}>
      <LifeLoopMark size={size} className="shrink-0 shadow-soft rounded-xl" />
      {!collapsed && (
        <div className="flex flex-col leading-none">
          <span className="text-[19px] font-extrabold tracking-tight text-ink-900">
            LIFE<span className="text-brand-700">LOOP</span>
          </span>
          {showTagline && (
            <span className="mt-1 text-[11px] font-medium tracking-wide text-ink-500">
              Remember • Remind • Live Better.
            </span>
          )}
        </div>
      )}
    </div>
  );
}

export function LifeLoopLoader({ label = 'Loading LIFELOOP…' }) {
  const uid = useId().replace(/:/g, '');
  return (
    <div className="flex flex-col items-center justify-center gap-4 py-12" role="status" aria-live="polite">
      <svg width="88" height="52" viewBox="0 0 120 72" fill="none" className="animate-loop-pulse">
        <defs>
          <linearGradient id={`load-${uid}`} x1="10" y1="12" x2="110" y2="60" gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor="#4C1D95" />
            <stop offset="50%" stopColor="#7C3AED" />
            <stop offset="100%" stopColor="#A78BFA" />
          </linearGradient>
        </defs>
        <path
          d="M60 36C52.1 24.4 44.3 17.5 34.5 17.5C23.5 17.5 16 25.8 16 36C16 46.2 23.5 54.5 34.5 54.5C44.3 54.5 52.1 47.6 60 36C67.9 24.4 75.7 17.5 85.5 17.5C96.5 17.5 104 25.8 104 36C104 46.2 96.5 54.5 85.5 54.5C75.7 54.5 67.9 47.6 60 36Z"
          stroke="#EAE2FE"
          strokeWidth="8"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <path
          d="M60 36C52.1 24.4 44.3 17.5 34.5 17.5C23.5 17.5 16 25.8 16 36C16 46.2 23.5 54.5 34.5 54.5C44.3 54.5 52.1 47.6 60 36C67.9 24.4 75.7 17.5 85.5 17.5C96.5 17.5 104 25.8 104 36C104 46.2 96.5 54.5 85.5 54.5C75.7 54.5 67.9 47.6 60 36Z"
          stroke={`url(#load-${uid})`}
          strokeWidth="8"
          strokeLinecap="round"
          strokeLinejoin="round"
          strokeDasharray="90 200"
          className="animate-loop-dash"
        />
      </svg>
      <p className="text-sm font-medium text-ink-500">{label}</p>
    </div>
  );
}

/**
 * Small, calm, friendly LIFELOOP AI companion orb for the dashboard & chat.
 */
export function CompanionAvatar({ size = 44, mood = 'calm', className = '' }) {
  const uid = useId().replace(/:/g, '');
  return (
    <div
      style={{ width: size, height: size }}
      className={`relative inline-flex items-center justify-center rounded-2xl bg-gradient-to-br from-lavender-100 to-brand-100 border border-brand-200/70 shadow-soft animate-gentle-float shrink-0 ${className}`}
      aria-hidden="true"
    >
      <svg width={size * 0.72} height={size * 0.72} viewBox="0 0 40 40" fill="none">
        <defs>
          <linearGradient id={`orb-${uid}`} x1="6" y1="6" x2="34" y2="34" gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor="#6D28D9" />
            <stop offset="100%" stopColor="#8B5CF6" />
          </linearGradient>
        </defs>
        <path
          d="M20 20C16.8 15.6 13.9 13 10.7 13C7.2 13 5 16 5 20C5 24 7.2 27 10.7 27C13.9 27 16.8 24.4 20 20C23.2 15.6 26.1 13 29.3 13C32.8 13 35 16 35 20C35 24 32.8 27 29.3 27C26.1 27 23.2 24.4 20 20Z"
          stroke={`url(#orb-${uid})`}
          strokeWidth="3.6"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <circle cx="10.7" cy="20" r="1.8" fill="#5B21B6" />
        <circle cx="29.3" cy="20" r="1.8" fill="#5B21B6" />
      </svg>
      <span
        className={`absolute -bottom-0.5 -right-0.5 h-3 w-3 rounded-full border-2 border-white ${
          mood === 'listening' ? 'bg-violet-500 animate-pulse' : 'bg-emerald-500'
        }`}
      />
    </div>
  );
}
