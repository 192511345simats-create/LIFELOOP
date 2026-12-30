import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { api } from '../services/api';

const AuthContext = createContext(null);

const SESSION_HINT_KEY = 'lifeloop_session_hint';

function isAuthEntryRoute() {
  if (typeof window === 'undefined') return false;
  const p = window.location.pathname;
  return p === '/login' || p === '/register';
}

/**
 * Real authentication context connected to /api/auth/*.
 * Never fabricates or hardcodes a fake logged-in user.
 */
export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [backendReachable, setBackendReachable] = useState(true);

  const refreshSession = useCallback(async ({ force = false } = {}) => {
    // Avoid firing an unauthenticated /auth/me probe on /login or /register
    // unless a prior login hint exists in this tab, preventing noisy 401 console logs.
    if (!force && isAuthEntryRoute() && !sessionStorage.getItem(SESSION_HINT_KEY)) {
      setUser(null);
      setBackendReachable(true);
      setLoading(false);
      return;
    }

    setLoading(true);
    try {
      const data = await api.get('/auth/me');
      const resolvedUser = data?.user ?? data ?? null;
      setUser(resolvedUser);
      if (resolvedUser) {
        sessionStorage.setItem(SESSION_HINT_KEY, '1');
      } else {
        sessionStorage.removeItem(SESSION_HINT_KEY);
      }
      setBackendReachable(true);
    } catch (err) {
      setUser(null);
      if (err.status === 401) {
        // Expected unauthenticated session — not an application error.
        sessionStorage.removeItem(SESSION_HINT_KEY);
        setBackendReachable(true);
      } else if (err.status === 0 || err.status >= 502) {
        setBackendReachable(false);
      } else {
        setBackendReachable(true);
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    refreshSession();
  }, [refreshSession]);

  const login = useCallback(async (credentials) => {
    const data = await api.post('/auth/login', credentials);
    const resolvedUser = data?.user ?? data ?? null;
    setUser(resolvedUser);
    if (resolvedUser) {
      sessionStorage.setItem(SESSION_HINT_KEY, '1');
    }
    setBackendReachable(true);
    return data;
  }, []);

  const register = useCallback(async (payload) => {
    const data = await api.post('/auth/register', payload);
    setBackendReachable(true);
    return data;
  }, []);

  const logout = useCallback(async () => {
    try {
      await api.post('/auth/logout');
    } finally {
      sessionStorage.removeItem(SESSION_HINT_KEY);
      setUser(null);
    }
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        loading,
        isAuthenticated: Boolean(user),
        backendReachable,
        refreshSession,
        login,
        register,
        logout,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
