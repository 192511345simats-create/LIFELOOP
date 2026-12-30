export const REMINDER_CATEGORIES = [
  { value: 'GENERAL', label: 'General', badgeClass: 'bg-lavender-100 text-brand-800 border-lavender-200' },
  { value: 'BILL', label: 'Bills', badgeClass: 'bg-amber-100 text-amber-800 border-amber-200' },
  { value: 'HEALTH', label: 'Health', badgeClass: 'bg-emerald-100 text-emerald-800 border-emerald-200' },
  { value: 'PERSONAL', label: 'Personal', badgeClass: 'bg-purple-100 text-purple-800 border-purple-200' },
  { value: 'HOUSEHOLD', label: 'Household', badgeClass: 'bg-indigo-100 text-indigo-800 border-indigo-200' },
  { value: 'FINANCE', label: 'Finance', badgeClass: 'bg-sky-100 text-sky-800 border-sky-200' },
  { value: 'STUDY', label: 'Study', badgeClass: 'bg-fuchsia-100 text-fuchsia-800 border-fuchsia-200' },
  { value: 'WORK', label: 'Work', badgeClass: 'bg-slate-100 text-slate-800 border-slate-200' },
  { value: 'IMPORTANT_DAY', label: 'Important Day', badgeClass: 'bg-rose-100 text-rose-800 border-rose-200' },
];

export const REMINDER_CATEGORY_MAP = Object.fromEntries(REMINDER_CATEGORIES.map((c) => [c.value, c]));

export const RECURRENCE_OPTIONS = [
  { value: 'ONCE', label: 'One-time', unitLabel: '' },
  { value: 'DAILY', label: 'Daily', unitLabel: 'day(s)' },
  { value: 'WEEKLY', label: 'Weekly', unitLabel: 'week(s)' },
  { value: 'MONTHLY', label: 'Monthly', unitLabel: 'month(s)' },
  { value: 'YEARLY', label: 'Yearly', unitLabel: 'year(s)' },
  { value: 'CUSTOM_DAYS', label: 'Custom interval (days)', unitLabel: 'day(s)' },
];

export const STATUS_BADGE_MAP = {
  ACTIVE: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  PAUSED: 'bg-amber-50 text-amber-700 border-amber-200',
  COMPLETED: 'bg-slate-100 text-slate-600 border-slate-200',
  CANCELLED: 'bg-rose-50 text-rose-700 border-rose-200',
  PENDING: 'bg-lavender-100 text-brand-800 border-lavender-200',
  SENT: 'bg-purple-100 text-purple-800 border-purple-200',
  SNOOZED: 'bg-sky-100 text-sky-800 border-sky-200',
  MISSED: 'bg-rose-100 text-rose-800 border-rose-200',
};

export function getReminderCategoryMeta(category) {
  return REMINDER_CATEGORY_MAP[category] || REMINDER_CATEGORY_MAP.GENERAL;
}

export function formatRecurrenceSummary(recurrenceType, interval = 1) {
  const n = Math.max(1, Number(interval) || 1);
  switch (recurrenceType) {
    case 'ONCE':
      return 'One-time';
    case 'DAILY':
      return n === 1 ? 'Every day' : `Every ${n} days`;
    case 'WEEKLY':
      return n === 1 ? 'Every week' : `Every ${n} weeks`;
    case 'MONTHLY':
      return n === 1 ? 'Every month' : `Every ${n} months`;
    case 'YEARLY':
      return n === 1 ? 'Every year' : `Every ${n} years`;
    case 'CUSTOM_DAYS':
      return n === 1 ? 'Every day' : `Every ${n} days`;
    default:
      return 'One-time';
  }
}

export function formatInstant(iso, timezone = 'Asia/Kolkata') {
  if (!iso) return '—';
  try {
    return new Intl.DateTimeFormat('en-IN', {
      day: 'numeric',
      month: 'short',
      hour: 'numeric',
      minute: '2-digit',
      timeZone: timezone,
    }).format(new Date(iso));
  } catch {
    return iso;
  }
}

export function formatDateOnly(isoDate) {
  if (!isoDate || typeof isoDate !== 'string') return '—';
  const match = isoDate.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!match) return isoDate;
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
  return new Intl.DateTimeFormat('en-IN', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(date);
}

export function formatTimeShort(timeStr) {
  if (!timeStr || typeof timeStr !== 'string') return '';
  const match = timeStr.match(/^(\d{2}):(\d{2})/);
  if (!match) return timeStr;
  const h = Number(match[1]);
  const m = match[2];
  const period = h >= 12 ? 'PM' : 'AM';
  const h12 = h % 12 === 0 ? 12 : h % 12;
  return `${h12}:${m} ${period}`;
}

export function getSnoozePresetIso(minutesFromNow, nowMs = Date.now()) {
  return new Date(nowMs + minutesFromNow * 60_000).toISOString();
}
