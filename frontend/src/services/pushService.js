import { api } from './api';

export function isPushSupported() {
  return (
    typeof window !== 'undefined' &&
    'serviceWorker' in navigator &&
    'PushManager' in window &&
    'Notification' in window
  );
}

export function isServiceWorkerSupported() {
  return typeof navigator !== 'undefined' && 'serviceWorker' in navigator;
}

export function getNotificationPermission() {
  if (typeof Notification === 'undefined') return 'unsupported';
  return Notification.permission; // 'granted' | 'denied' | 'default'
}

export function urlBase64ToUint8Array(base64String) {
  const padding = '='.repeat((4 - (base64String.length % 4)) % 4);
  const base64 = (base64String + padding).replace(/-/g, '+').replace(/_/g, '/');
  const raw = window.atob(base64);
  const output = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) {
    output[i] = raw.charCodeAt(i);
  }
  return output;
}

export function toSubscriptionPayload(sub) {
  const json = sub.toJSON();
  return {
    endpoint: json.endpoint,
    keys: {
      p256dh: json.keys?.p256dh || '',
      auth: json.keys?.auth || '',
    },
    userAgent: typeof navigator !== 'undefined' ? navigator.userAgent.slice(0, 290) : '',
  };
}

let swUpdateListeners = new Set();
let waitingWorkerRef = null;

export function onServiceWorkerUpdate(listener) {
  swUpdateListeners.add(listener);
  if (waitingWorkerRef) listener(waitingWorkerRef);
  return () => swUpdateListeners.delete(listener);
}

export function activateWaitingServiceWorker() {
  if (waitingWorkerRef) {
    waitingWorkerRef.postMessage({ type: 'SKIP_WAITING' });
  }
}

export async function registerServiceWorker() {
  if (!isServiceWorkerSupported()) return null;
  try {
    const registration = await navigator.serviceWorker.register('/sw.js', { scope: '/' });

    if (registration.waiting) {
      waitingWorkerRef = registration.waiting;
      swUpdateListeners.forEach((fn) => fn(waitingWorkerRef));
    }

    registration.addEventListener('updatefound', () => {
      const installing = registration.installing;
      if (!installing) return;
      installing.addEventListener('statechange', () => {
        if (installing.state === 'installed' && navigator.serviceWorker.controller) {
          waitingWorkerRef = installing;
          swUpdateListeners.forEach((fn) => fn(waitingWorkerRef));
        }
      });
    });

    // Reload once after user triggers SKIP_WAITING so new assets take over cleanly
    let refreshing = false;
    navigator.serviceWorker.addEventListener('controllerchange', () => {
      if (refreshing) return;
      refreshing = true;
      window.location.reload();
    });

    return registration;
  } catch {
    return null;
  }
}

export async function getActiveRegistration() {
  if (!isServiceWorkerSupported()) return null;
  const existing = await navigator.serviceWorker.getRegistration('/');
  if (existing) return existing;
  return registerServiceWorker();
}

export async function getCurrentPushSubscription() {
  if (!isPushSupported()) return null;
  const reg = await getActiveRegistration();
  if (!reg) return null;
  return reg.pushManager.getSubscription();
}

/**
 * Explicitly requests Notification permission ONLY when triggered by user interaction,
 * then subscribes via PushManager and registers the subscription with the authenticated backend.
 */
export async function subscribeBrowserPush(vapidPublicKey, { forceRenew = false } = {}) {
  if (!isPushSupported()) {
    throw new Error('Push notifications are not supported in this browser. Try Chrome or Edge.');
  }
  if (!vapidPublicKey) {
    throw new Error('Server VAPID public key is not configured.');
  }

  const permission = await Notification.requestPermission();
  if (permission !== 'granted') {
    throw new Error(
      permission === 'denied'
        ? 'Notification permission was blocked. Enable notifications for this site in your browser settings.'
        : 'Notification permission was dismissed.'
    );
  }

  const reg = await getActiveRegistration();
  if (!reg) {
    throw new Error('Service Worker could not be registered. Ensure you are on HTTPS or localhost.');
  }
  await navigator.serviceWorker.ready;

  let subscription = await reg.pushManager.getSubscription();
  if (subscription && forceRenew) {
    const oldEndpoint = subscription.endpoint;
    await subscription.unsubscribe().catch(() => {});
    await api.delete(`/notifications/push/subscriptions?endpoint=${encodeURIComponent(oldEndpoint)}`).catch(() => {});
    subscription = null;
  }

  if (!subscription) {
    subscription = await reg.pushManager.subscribe({
      userVisibleOnly: true,
      applicationServerKey: urlBase64ToUint8Array(vapidPublicKey),
    });
  }

  return api.post('/notifications/push/subscriptions', toSubscriptionPayload(subscription));
}

export async function unsubscribeBrowserPush() {
  if (!isPushSupported()) return;
  const reg = await getActiveRegistration();
  if (!reg) return;
  const sub = await reg.pushManager.getSubscription();
  if (!sub) return;
  const endpoint = sub.endpoint;
  await sub.unsubscribe().catch(() => {});
  await api.delete(`/notifications/push/subscriptions?endpoint=${encodeURIComponent(endpoint)}`);
}
