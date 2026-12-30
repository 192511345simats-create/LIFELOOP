const API_BASE = import.meta.env.VITE_API_BASE_URL || '/api';

export class ApiError extends Error {
  constructor(message, status, data = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.data = data;
  }
}

function readCookie(name) {
  const match = document.cookie.match(new RegExp(`(^|; )${name}=([^;]*)`));
  return match ? decodeURIComponent(match[2]) : null;
}

async function ensureCsrfToken() {
  const existing = readCookie('XSRF-TOKEN');
  if (existing) return existing;
  try {
    const res = await fetch(`${API_BASE}/auth/csrf`, { credentials: 'include' });
    if (res.ok) {
      const data = await res.json();
      return readCookie('XSRF-TOKEN') || data?.token || null;
    }
  } catch {
    return null;
  }
  return null;
}

async function request(path, options = {}) {
  const { method = 'GET', body, headers = {}, signal } = options;
  const upperMethod = method.toUpperCase();
  const isMutating = ['POST', 'PUT', 'PATCH', 'DELETE'].includes(upperMethod);

  const csrfHeaders = {};
  if (isMutating) {
    const token = await ensureCsrfToken();
    if (token) csrfHeaders['X-XSRF-TOKEN'] = token;
  }

  const isFormData = body instanceof FormData;
  const config = {
    method: upperMethod,
    credentials: 'include',
    signal,
    headers: {
      ...(isFormData ? {} : { 'Content-Type': 'application/json' }),
      ...csrfHeaders,
      ...headers,
    },
    ...(body !== undefined ? { body: isFormData ? body : JSON.stringify(body) } : {}),
  };

  let response;
  try {
    response = await fetch(`${API_BASE}${path}`, config);
  } catch {
    throw new ApiError(
      'Backend server is not reachable yet. Start the Spring Boot service to connect live data.',
      0
    );
  }

  const contentType = response.headers.get('content-type') || '';
  const data = contentType.includes('application/json') ? await response.json() : null;

  if (!response.ok) {
    const firstFieldError =
      data?.fieldErrors && typeof data.fieldErrors === 'object'
        ? Object.values(data.fieldErrors)[0]
        : null;
    const message =
      firstFieldError || data?.message || data?.error || `Request failed (${response.status})`;
    throw new ApiError(message, response.status, data);
  }

  return data;
}

export const api = {
  get: (path, options) => request(path, { ...options, method: 'GET' }),
  post: (path, body, options) => request(path, { ...options, method: 'POST', body }),
  put: (path, body, options) => request(path, { ...options, method: 'PUT', body }),
  patch: (path, body, options) => request(path, { ...options, method: 'PATCH', body }),
  delete: (path, options) => request(path, { ...options, method: 'DELETE' }),
};
