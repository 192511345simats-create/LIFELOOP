/* LIFELOOP Service Worker v2
 * - Static app-shell caching ONLY (never caches /api/* or private user data!)
 * - Branded offline fallback page for navigation failures
 * - Explicit update lifecycle via SKIP_WAITING message
 * - RFC 8291 Web Push display with duplicate-collapsing tag
 * - Safe same-origin notificationclick navigation
 * - pushsubscriptionchange listener notifying active tabs for automatic renewal
 */

const CACHE_VERSION = 'lifeloop-static-v2';
const OFFLINE_URL = '/offline.html';

const PRECACHE_ASSETS = [
  OFFLINE_URL,
  '/manifest.webmanifest',
  '/favicon.svg',
  '/logo-icon.svg',
  '/icon-192.png',
  '/icon-512.png',
  '/icon-maskable-512.png',
];

function isSafeRelativeRoute(route) {
  return typeof route === 'string' && /^\/(?!\/|\\)/.test(route);
}

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_VERSION).then((cache) =>
      // Precache individually so one missing asset never breaks installation
      Promise.allSettled(PRECACHE_ASSETS.map((url) => cache.add(url)))
    )
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter((key) => key.startsWith('lifeloop-') && key !== CACHE_VERSION)
            .map((oldKey) => caches.delete(oldKey))
        )
      )
      .then(() => self.clients.claim())
  );
});

self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'SKIP_WAITING') {
    self.skipWaiting();
  }
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;

  const url = new URL(request.url);
  // NEVER intercept cross-origin or private /api/* requests!
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/')) return;

  // Navigation requests: network-first with branded offline fallback
  if (request.mode === 'navigate') {
    event.respondWith(
      fetch(request).catch(() => caches.match(OFFLINE_URL))
    );
    return;
  }

  // Strictly cache only public static assets (icons, manifest, Vite hashed assets, offline page)
  const isStaticAsset =
    PRECACHE_ASSETS.includes(url.pathname) ||
    url.pathname.startsWith('/assets/') ||
    /\.(?:png|svg|jpg|jpeg|webp|ico|woff2?|css|js)$/i.test(url.pathname);

  if (!isStaticAsset) return;

  event.respondWith(
    caches.match(request).then((cached) => {
      const networkFetch = fetch(request)
        .then((response) => {
          if (response && response.ok && response.type === 'basic') {
            const copy = response.clone();
            caches.open(CACHE_VERSION).then((cache) => cache.put(request, copy));
          }
          return response;
        })
        .catch(() => cached);
      return cached || networkFetch;
    })
  );
});

self.addEventListener('push', (event) => {
  if (!event.data) return;
  let data = {
    title: 'LIFELOOP Reminder',
    body: 'You have a reminder due.',
    route: '/reminders',
    tag: 'lifeloop-reminder',
  };
  try {
    const parsed = event.data.json();
    data = { ...data, ...parsed };
  } catch {
    data.body = event.data.text() || data.body;
  }

  const safeRoute = isSafeRelativeRoute(data.route) ? data.route : '/reminders';
  const title = String(data.title || 'LIFELOOP Reminder').slice(0, 120);
  const body = String(data.body || 'Open LIFELOOP to view details.').slice(0, 240);

  event.waitUntil(
    self.registration.showNotification(title, {
      body,
      icon: '/icon-192.png',
      badge: '/icon-192.png',
      tag: String(data.tag || 'lifeloop-reminder').slice(0, 120),
      renotify: false,
      data: { route: safeRoute, timestamp: data.timestamp || Date.now() },
    })
  );
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const candidate = event.notification.data?.route;
  const targetRoute = isSafeRelativeRoute(candidate) ? candidate : '/reminders';
  const targetUrl = new URL(targetRoute, self.location.origin).href;

  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((clients) => {
      for (const client of clients) {
        if (client.url.startsWith(self.location.origin) && 'focus' in client) {
          if ('navigate' in client) {
            return client.navigate(targetUrl).then((navigated) => (navigated || client).focus());
          }
          return client.focus();
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(targetUrl);
      }
      return undefined;
    })
  );
});

self.addEventListener('pushsubscriptionchange', (event) => {
  // Notify open LIFELOOP tabs so authenticated session re-subscribes with CSRF protection
  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((clients) => {
      for (const client of clients) {
        client.postMessage({ type: 'PUSH_SUBSCRIPTION_CHANGED' });
      }
    })
  );
});
