import React, { useState, useRef, useEffect, useCallback } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Bell, Menu, LogIn, LogOut, Settings, User, ChevronDown, Check } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { api } from '../../services/api';
import { VoiceStatusPill } from '../voice/VoiceAssistantOverlay';
import { formatInstant } from '../../utils/reminderUtils';

export function Topbar({ onOpenMobileMenu }) {
  const { user, isAuthenticated, logout } = useAuth();
  const [menuOpen, setMenuOpen] = useState(false);
  const [notifOpen, setNotifOpen] = useState(false);
  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const menuRef = useRef(null);
  const notifRef = useRef(null);
  const navigate = useNavigate();

  const fetchNotifications = useCallback(async () => {
    if (!isAuthenticated) {
      setNotifications([]);
      setUnreadCount(0);
      return;
    }
    try {
      const data = await api.get('/notifications');
      setNotifications(Array.isArray(data?.items) ? data.items : []);
      setUnreadCount(Number(data?.unreadCount || 0));
    } catch {
      // Keep silent if backend temporarily unreachable
    }
  }, [isAuthenticated]);

  useEffect(() => {
    fetchNotifications();
    if (!isAuthenticated) return undefined;
    const interval = setInterval(fetchNotifications, 30000);
    return () => clearInterval(interval);
  }, [isAuthenticated, fetchNotifications]);

  const handleMarkRead = async (id) => {
    try {
      await api.post(`/notifications/${id}/read`, {});
      fetchNotifications();
    } catch {
      // ignore
    }
  };

  const handleMarkAllRead = async () => {
    try {
      await api.post('/notifications/read-all', {});
      fetchNotifications();
    } catch {
      // ignore
    }
  };

  const todayLabel = new Intl.DateTimeFormat('en-IN', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  }).format(new Date());

  useEffect(() => {
    const handleClickOutside = (e) => {
      if (menuRef.current && !menuRef.current.contains(e.target)) setMenuOpen(false);
      if (notifRef.current && !notifRef.current.contains(e.target)) setNotifOpen(false);
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  const initials = user?.fullName
    ? user.fullName
        .split(' ')
        .map((n) => n[0])
        .slice(0, 2)
        .join('')
        .toUpperCase()
    : null;

  const handleLogout = async () => {
    setMenuOpen(false);
    await logout();
    navigate('/login');
  };

  return (
    <header className="sticky top-0 z-30 flex h-[72px] items-center justify-between border-b border-lavender-200/80 bg-white/85 px-4 backdrop-blur-md sm:px-6 lg:px-8">
      <div className="flex items-center gap-3 min-w-0">
        <button
          type="button"
          onClick={onOpenMobileMenu}
          className="btn-ghost p-2 lg:hidden"
          aria-label="Open navigation menu"
        >
          <Menu className="h-5 w-5" />
        </button>

        <div className="min-w-0">
          <p className="truncate text-sm font-medium text-ink-500">{todayLabel}</p>
        </div>
      </div>

      <div className="flex items-center gap-2 sm:gap-3">
        {/* Hey LIFELOOP voice wake status pill */}
        <VoiceStatusPill />

        {/* Notifications dropdown */}
        <div className="relative" ref={notifRef}>
          <button
            type="button"
            onClick={() => {
              const next = !notifOpen;
              setNotifOpen(next);
              if (next) fetchNotifications();
            }}
            className="relative inline-flex h-10 w-10 items-center justify-center rounded-xl border border-lavender-200 bg-white text-ink-600 transition-colors hover:bg-lavender-50 hover:text-brand-700"
            aria-label="Notifications"
            aria-expanded={notifOpen}
          >
            <Bell className="h-[18px] w-[18px]" />
            {unreadCount > 0 && (
              <span className="absolute -right-1 -top-1 flex h-5 min-w-[20px] items-center justify-center rounded-full bg-brand-700 px-1 text-[10px] font-bold text-white ring-2 ring-white">
                {unreadCount > 9 ? '9+' : unreadCount}
              </span>
            )}
          </button>

          {notifOpen && (
            <div className="absolute right-0 mt-2 w-80 sm:w-96 rounded-2xl border border-lavender-200 bg-white p-4 shadow-float animate-fade-in">
              <div className="flex items-center justify-between pb-2.5 border-b border-lavender-100">
                <div className="flex items-center gap-2">
                  <h3 className="text-sm font-semibold text-ink-900">Notifications</h3>
                  {unreadCount > 0 && (
                    <span className="badge-soft text-[10px] py-0.5">{unreadCount} unread</span>
                  )}
                </div>
                <div className="flex items-center gap-2">
                  {unreadCount > 0 && (
                    <button
                      type="button"
                      onClick={handleMarkAllRead}
                      className="text-[11px] font-medium text-ink-500 hover:text-brand-700"
                    >
                      Mark all read
                    </button>
                  )}
                  <Link
                    to="/reminders"
                    onClick={() => setNotifOpen(false)}
                    className="text-xs font-medium text-brand-700 hover:text-brand-800"
                  >
                    Reminders
                  </Link>
                </div>
              </div>

              {!isAuthenticated ? (
                <p className="py-6 text-center text-xs text-ink-500">
                  Sign in to receive your personal reminders and alerts.
                </p>
              ) : notifications.length === 0 ? (
                <p className="py-6 text-center text-xs text-ink-500">
                  No notifications yet. Due reminders will appear here.
                </p>
              ) : (
                <ul className="mt-2 max-h-80 divide-y divide-lavender-100 overflow-y-auto">
                  {notifications.slice(0, 12).map((n) => (
                    <li
                      key={n.id}
                      className={`py-2.5 px-2 rounded-lg transition-colors ${n.read ? 'opacity-70' : 'bg-lavender-50/70'}`}
                    >
                      <div className="flex items-start justify-between gap-2">
                        <Link
                          to="/reminders"
                          onClick={() => {
                            if (!n.read) handleMarkRead(n.id);
                            setNotifOpen(false);
                          }}
                          className="min-w-0 flex-1"
                        >
                          <p className="text-xs font-semibold text-ink-900 truncate">{n.title}</p>
                          <p className="mt-0.5 text-[11px] text-ink-600 line-clamp-2">{n.body}</p>
                          <p className="mt-1 text-[10px] text-ink-400">
                            {formatInstant(n.deliveredAt || n.createdAt, user?.timezone || 'Asia/Kolkata')}
                          </p>
                        </Link>
                        {!n.read && (
                          <button
                            type="button"
                            onClick={() => handleMarkRead(n.id)}
                            className="rounded-md p-1 text-brand-700 hover:bg-lavender-200/60"
                            title="Mark as read"
                            aria-label="Mark notification as read"
                          >
                            <Check className="h-3.5 w-3.5" />
                          </button>
                        )}
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </div>

        {/* Profile / Auth control */}
        {isAuthenticated ? (
          <div className="relative" ref={menuRef}>
            <button
              type="button"
              onClick={() => setMenuOpen((prev) => !prev)}
              className="flex items-center gap-2.5 rounded-xl border border-lavender-200 bg-white px-2.5 py-1.5 text-left transition-colors hover:bg-lavender-50"
              aria-expanded={menuOpen}
            >
              <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-brand-700 text-xs font-bold text-white">
                {initials || <User className="h-4 w-4" />}
              </span>
              <span className="hidden sm:block max-w-[140px] truncate text-sm font-semibold text-ink-800">
                {user.fullName}
              </span>
              <ChevronDown className="hidden sm:block h-4 w-4 text-ink-400" />
            </button>

            {menuOpen && (
              <div className="absolute right-0 mt-2 w-56 rounded-2xl border border-lavender-200 bg-white p-2 shadow-float animate-fade-in">
                <div className="px-3 py-2 border-b border-lavender-100 mb-1">
                  <p className="truncate text-sm font-semibold text-ink-900">{user.fullName}</p>
                  <p className="truncate text-xs text-ink-500">{user.email}</p>
                </div>
                <Link
                  to="/settings"
                  onClick={() => setMenuOpen(false)}
                  className="flex items-center gap-2.5 rounded-xl px-3 py-2 text-sm text-ink-700 hover:bg-lavender-50 hover:text-brand-800"
                >
                  <Settings className="h-4 w-4" />
                  Settings
                </Link>
                <button
                  type="button"
                  onClick={handleLogout}
                  className="flex w-full items-center gap-2.5 rounded-xl px-3 py-2 text-sm text-rose-600 hover:bg-rose-50"
                >
                  <LogOut className="h-4 w-4" />
                  Sign out
                </button>
              </div>
            )}
          </div>
        ) : (
          <Link to="/login" className="btn-secondary py-2 px-3.5 text-xs sm:text-sm">
            <LogIn className="h-4 w-4" />
            <span>Sign in</span>
          </Link>
        )}
      </div>
    </header>
  );
}
