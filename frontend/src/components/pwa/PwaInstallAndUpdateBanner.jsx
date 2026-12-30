import React, { useEffect, useState } from 'react';
import { Download, RefreshCw, X } from 'lucide-react';
import { activateWaitingServiceWorker, onServiceWorkerUpdate } from '../../services/pushService';

export function PwaInstallAndUpdateBanner() {
  const [deferredPrompt, setDeferredPrompt] = useState(null);
  const [dismissedInstall, setDismissedInstall] = useState(false);
  const [updateWaiting, setUpdateWaiting] = useState(false);

  useEffect(() => {
    const onBeforeInstall = (e) => {
      e.preventDefault();
      setDeferredPrompt(e);
    };
    const onInstalled = () => {
      setDeferredPrompt(null);
    };

    window.addEventListener('beforeinstallprompt', onBeforeInstall);
    window.addEventListener('appinstalled', onInstalled);
    const cleanupUpdate = onServiceWorkerUpdate(() => setUpdateWaiting(true));

    return () => {
      window.removeEventListener('beforeinstallprompt', onBeforeInstall);
      window.removeEventListener('appinstalled', onInstalled);
      cleanupUpdate();
    };
  }, []);

  const handleInstall = async () => {
    if (!deferredPrompt) return;
    deferredPrompt.prompt();
    try {
      await deferredPrompt.userChoice;
    } finally {
      setDeferredPrompt(null);
    }
  };

  if (updateWaiting) {
    return (
      <div
        role="status"
        className="mx-auto mt-3 flex max-w-6xl items-center justify-between gap-3 rounded-2xl border border-brand-200 bg-brand-700 px-4 py-3 text-xs text-white shadow-soft sm:mx-6 lg:mx-8"
      >
        <div className="flex items-center gap-2.5">
          <RefreshCw className="h-4 w-4 shrink-0" />
          <span className="font-medium">A new version of LIFELOOP is ready.</span>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={activateWaitingServiceWorker}
            className="rounded-lg bg-white px-3 py-1.5 text-xs font-semibold text-brand-800 hover:bg-lavender-50"
          >
            Update now
          </button>
          <button
            type="button"
            onClick={() => setUpdateWaiting(false)}
            aria-label="Dismiss update notice"
            className="rounded-lg p-1 hover:bg-white/15"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>
    );
  }

  if (deferredPrompt && !dismissedInstall) {
    return (
      <div className="mx-4 mt-3 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-brand-200 bg-white px-4 py-3 text-xs shadow-soft sm:mx-6 lg:mx-8">
        <div className="flex items-center gap-2.5 min-w-0">
          <img src="/icon-192.png" alt="LIFELOOP" className="h-8 w-8 rounded-lg shrink-0" />
          <div className="min-w-0">
            <p className="font-semibold text-ink-900">Install LIFELOOP</p>
            <p className="text-[11px] text-ink-500 truncate">Add to your desktop or home screen for faster access &amp; background reminders.</p>
          </div>
        </div>
        <div className="flex items-center gap-2">
          <button type="button" onClick={handleInstall} className="btn-primary py-1.5 px-3 text-xs">
            <Download className="h-3.5 w-3.5" />
            Install
          </button>
          <button
            type="button"
            onClick={() => setDismissedInstall(true)}
            aria-label="Dismiss install prompt"
            className="rounded-lg p-1.5 text-ink-400 hover:bg-lavender-100 hover:text-ink-700"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>
    );
  }

  return null;
}
