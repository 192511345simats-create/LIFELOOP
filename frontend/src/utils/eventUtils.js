export const EVENT_CATEGORIES = [
  { value: 'BIRTHDAY', label: 'Birthday', shortLabel: 'Birthday', badgeClass: 'bg-purple-100 text-purple-800 border-purple-200' },
  { value: 'ANNIVERSARY', label: 'Anniversary', shortLabel: 'Anniversary', badgeClass: 'bg-fuchsia-100 text-fuchsia-800 border-fuchsia-200' },
  { value: 'EXAM', label: 'Exam', shortLabel: 'Exam', badgeClass: 'bg-amber-100 text-amber-800 border-amber-200' },
  { value: 'MEETING', label: 'Meeting', shortLabel: 'Meeting', badgeClass: 'bg-indigo-100 text-indigo-800 border-indigo-200' },
  { value: 'APPOINTMENT', label: 'Appointment', shortLabel: 'Appointment', badgeClass: 'bg-sky-100 text-sky-800 border-sky-200' },
  { value: 'FUNCTION', label: 'Function', shortLabel: 'Function', badgeClass: 'bg-rose-100 text-rose-800 border-rose-200' },
  { value: 'CUSTOM', label: 'Custom Event', shortLabel: 'Custom', badgeClass: 'bg-lavender-100 text-brand-800 border-lavender-200' },
];

export const CATEGORY_MAP = Object.fromEntries(EVENT_CATEGORIES.map((c) => [c.value, c]));

export const REMINDER_OFFSET_PRESETS = [
  { value: '', label: 'No reminder offset' },
  { value: '0', label: 'On the same day' },
  { value: '1', label: '1 day before' },
  { value: '2', label: '2 days before' },
  { value: '3', label: '3 days before' },
  { value: '7', label: '1 week before' },
  { value: 'custom', label: 'Custom days before…' },
];

export const WEEKDAY_LABELS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

export function getCategoryMeta(category) {
  return CATEGORY_MAP[category] || CATEGORY_MAP.CUSTOM;
}

export function isLeapYear(year) {
  return (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0;
}

export function pad2(n) {
  return String(n).padStart(2, '0');
}

export function toIsoDate(year, monthIndex, day) {
  return `${year}-${pad2(monthIndex + 1)}-${pad2(day)}`;
}

export function formatEventDate(isoDate) {
  if (!isoDate || typeof isoDate !== 'string') return '—';
  const match = isoDate.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!match) return isoDate;
  const year = Number(match[1]);
  const month = Number(match[2]) - 1;
  const day = Number(match[3]);
  const date = new Date(Date.UTC(year, month, day));
  if (Number.isNaN(date.getTime())) return isoDate;
  return new Intl.DateTimeFormat('en-IN', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(date);
}

export function formatEventTime(timeStr) {
  if (!timeStr || typeof timeStr !== 'string') return '';
  const match = timeStr.match(/^(\d{2}):(\d{2})/);
  if (!match) return timeStr;
  const hour24 = Number(match[1]);
  const minute = Number(match[2]);
  if (hour24 > 23 || minute > 59) return timeStr;
  const period = hour24 >= 12 ? 'PM' : 'AM';
  const hour12 = hour24 % 12 === 0 ? 12 : hour24 % 12;
  return `${hour12}:${pad2(minute)} ${period}`;
}

export function formatCountdown(daysUntil, isToday, isPast) {
  if (isToday || daysUntil === 0) return 'Today';
  if (daysUntil === 1) return 'Tomorrow';
  if (daysUntil > 1) return `In ${daysUntil} days`;
  if (isPast || daysUntil < 0) {
    const ago = Math.abs(daysUntil);
    return ago === 1 ? 'Yesterday' : `${ago} days ago`;
  }
  return '';
}

export function formatReminderOffset(days) {
  if (days === null || days === undefined || days === '') return 'None';
  const num = Number(days);
  if (!Number.isFinite(num) || num < 0) return 'None';
  if (num === 0) return 'On the day';
  if (num === 1) return '1 day before';
  if (num === 7) return '1 week before';
  return `${num} days before`;
}

export function getReminderPresetSelection(offsetDays) {
  if (offsetDays === null || offsetDays === undefined || offsetDays === '') return '';
  const str = String(offsetDays);
  if (['0', '1', '2', '3', '7'].includes(str)) return str;
  return 'custom';
}

export function resolveEventDateInMonth(event, year, monthIndex) {
  if (!event || !event.eventDate) return null;
  const baseMatch = String(event.eventDate).match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!baseMatch) return null;
  const baseYear = Number(baseMatch[1]);
  const baseMonthIndex = Number(baseMatch[2]) - 1;
  const baseDay = Number(baseMatch[3]);

  if (event.recurrenceType === 'YEARLY') {
    if (baseMonthIndex !== monthIndex) return null;
    const day = baseMonthIndex === 1 && baseDay === 29 && !isLeapYear(year) ? 28 : baseDay;
    return toIsoDate(year, monthIndex, day);
  }

  if (baseYear === year && baseMonthIndex === monthIndex) {
    return toIsoDate(year, monthIndex, baseDay);
  }

  if (event.nextOccurrenceDate && typeof event.nextOccurrenceDate === 'string') {
    const nextMatch = event.nextOccurrenceDate.match(/^(\d{4})-(\d{2})-(\d{2})$/);
    if (nextMatch && Number(nextMatch[1]) === year && Number(nextMatch[2]) - 1 === monthIndex) {
      return event.nextOccurrenceDate;
    }
  }
  return null;
}

export function buildMonthCalendarGrid(year, monthIndex, events = [], todayIso = null) {
  const firstDayOfWeek = new Date(Date.UTC(year, monthIndex, 1)).getUTCDay();
  const daysInMonth = new Date(Date.UTC(year, monthIndex + 1, 0)).getUTCDate();

  const eventsByDate = new Map();
  for (const event of events) {
    const dateKey = resolveEventDateInMonth(event, year, monthIndex);
    if (!dateKey) continue;
    if (!eventsByDate.has(dateKey)) {
      eventsByDate.set(dateKey, []);
    }
    eventsByDate.get(dateKey).push(event);
  }

  const cells = [];
  for (let i = 0; i < firstDayOfWeek; i += 1) {
    cells.push({ key: `pad-start-${i}`, day: null, isoDate: null, events: [], isToday: false });
  }

  for (let day = 1; day <= daysInMonth; day += 1) {
    const isoDate = toIsoDate(year, monthIndex, day);
    const dayEvents = (eventsByDate.get(isoDate) || []).slice().sort((a, b) => {
      const ta = a.eventTime || '99:99';
      const tb = b.eventTime || '99:99';
      if (ta !== tb) return ta.localeCompare(tb);
      return String(a.title || '').localeCompare(String(b.title || ''));
    });
    cells.push({
      key: isoDate,
      day,
      isoDate,
      events: dayEvents,
      isToday: Boolean(todayIso && isoDate === todayIso),
    });
  }

  while (cells.length % 7 !== 0) {
    cells.push({ key: `pad-end-${cells.length}`, day: null, isoDate: null, events: [], isToday: false });
  }

  return cells;
}

export function getLocalTodayIso(timeZone = 'Asia/Kolkata') {
  try {
    const parts = new Intl.DateTimeFormat('en-CA', {
      timeZone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    }).formatToParts(new Date());
    const map = Object.fromEntries(parts.map((p) => [p.type, p.value]));
    if (map.year && map.month && map.day) {
      return `${map.year}-${map.month}-${map.day}`;
    }
  } catch {
    // fallback below
  }
  const now = new Date();
  return toIsoDate(now.getFullYear(), now.getMonth(), now.getDate());
}

export function formatMonthHeading(year, monthIndex) {
  const date = new Date(Date.UTC(year, monthIndex, 1));
  return new Intl.DateTimeFormat('en-IN', {
    month: 'long',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(date);
}
