import React from 'react';
import { NavLink } from 'react-router-dom';
import {
  Home,
  Sparkles,
  Brain,
  FileText,
  KeyRound,
  Wallet,
  CalendarHeart,
  BellRing,
  Building2,
  Users,
  Settings,
  PanelLeftClose,
  PanelLeftOpen,
  X,
} from 'lucide-react';
import { LifeLoopLogo } from '../brand/LifeLoopLogo';

export const NAV_ITEMS = [
  { to: '/', label: 'Home', icon: Home, end: true },
  { to: '/assistant', label: 'AI Assistant', icon: Sparkles },
  { to: '/memory', label: 'My Memory', icon: Brain },
  { to: '/documents', label: 'Documents', icon: FileText },
  { to: '/vault', label: 'Password Vault', icon: KeyRound },
  { to: '/money', label: 'Money', icon: Wallet },
  { to: '/important-days', label: 'Important Days', icon: CalendarHeart },
  { to: '/reminders', label: 'Reminders', icon: BellRing },
  { to: '/household', label: 'Household', icon: Building2 },
  { to: '/family', label: 'Family', icon: Users },
  { to: '/settings', label: 'Settings', icon: Settings },
];

export function Sidebar({ collapsed, onToggleCollapse, mobileOpen, onCloseMobile }) {
  return (
    <>
      {/* Mobile backdrop */}
      {mobileOpen && (
        <div
          className="fixed inset-0 z-40 bg-ink-900/25 backdrop-blur-[2px] lg:hidden"
          onClick={onCloseMobile}
          aria-hidden="true"
        />
      )}

      <aside
        className={`fixed inset-y-0 left-0 z-50 flex flex-col border-r border-lavender-200/90 bg-white transition-all duration-200 ease-out lg:static lg:z-auto ${
          collapsed ? 'lg:w-[78px]' : 'lg:w-[252px]'
        } ${mobileOpen ? 'translate-x-0 w-[264px]' : '-translate-x-full lg:translate-x-0'}`}
        aria-label="Primary navigation"
      >
        {/* Brand header */}
        <div className={`flex h-[72px] items-center border-b border-lavender-100 ${collapsed ? 'justify-center px-2' : 'justify-between px-5'}`}>
          <NavLink to="/" onClick={onCloseMobile} className="focus-visible:ring-offset-2 rounded-xl">
            <LifeLoopLogo collapsed={collapsed} size={34} />
          </NavLink>

          <button
            type="button"
            onClick={onCloseMobile}
            className="btn-ghost p-2 lg:hidden"
            aria-label="Close navigation menu"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {/* Nav items */}
        <nav className="flex-1 overflow-y-auto px-3 py-4 space-y-1">
          {NAV_ITEMS.map(({ to, label, icon: Icon, end }) => (
            <NavLink
              key={to}
              to={to}
              end={end}
              onClick={onCloseMobile}
              title={collapsed ? label : undefined}
              className={({ isActive }) =>
                `group flex items-center gap-3 rounded-xl px-3 py-2.5 text-sm font-medium transition-all duration-150 ${
                  collapsed ? 'justify-center' : ''
                } ${
                  isActive
                    ? 'bg-lavender-100 text-brand-800 shadow-[inset_0_0_0_1px_rgba(124,58,237,0.14)]'
                    : 'text-ink-600 hover:bg-lavender-50 hover:text-ink-900'
                }`
              }
            >
              {({ isActive }) => (
                <>
                  <Icon
                    className={`h-[19px] w-[19px] shrink-0 transition-colors ${
                      isActive ? 'text-brand-700' : 'text-ink-400 group-hover:text-brand-600'
                    }`}
                    strokeWidth={isActive ? 2.2 : 1.9}
                  />
                  {!collapsed && <span className="truncate">{label}</span>}
                </>
              )}
            </NavLink>
          ))}
        </nav>

        {/* Bottom collapse control (desktop) */}
        <div className="hidden lg:flex flex-col border-t border-lavender-100 p-3 gap-2">
          {!collapsed && (
            <p className="px-2 text-[11px] font-medium text-ink-400 tracking-wide">
              Remember • Remind • Live Better.
            </p>
          )}
          <button
            type="button"
            onClick={onToggleCollapse}
            className={`btn-ghost w-full text-xs text-ink-500 ${collapsed ? 'justify-center px-2' : 'justify-start'}`}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
          >
            {collapsed ? (
              <PanelLeftOpen className="h-[18px] w-[18px]" />
            ) : (
              <>
                <PanelLeftClose className="h-[18px] w-[18px]" />
                <span>Collapse sidebar</span>
              </>
            )}
          </button>
        </div>
      </aside>
    </>
  );
}
