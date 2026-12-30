const UPPER = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
const LOWER = 'abcdefghijkmnopqrstuvwxyz';
const DIGITS = '23456789';
const SYMBOLS = '!@#$%^&*()-_=+[]{};:,.?';

function secureRandomIndex(max) {
  const buf = new Uint32Array(1);
  const limit = Math.floor(0xffffffff / max) * max;
  let value;
  do {
    globalThis.crypto.getRandomValues(buf);
    value = buf[0];
  } while (value >= limit);
  return value % max;
}

/**
 * Generates a cryptographically strong random password using Web Crypto API.
 * Never uses Math.random().
 */
export function generateSecurePassword({
  length = 18,
  uppercase = true,
  lowercase = true,
  digits = true,
  symbols = true,
} = {}) {
  const pools = [];
  if (uppercase) pools.push(UPPER);
  if (lowercase) pools.push(LOWER);
  if (digits) pools.push(DIGITS);
  if (symbols) pools.push(SYMBOLS);
  if (pools.length === 0) pools.push(LOWER, DIGITS);

  const safeLen = Math.max(10, Math.min(64, length));
  const combined = pools.join('');
  const chars = [];

  // Guarantee at least one character from each selected character class
  for (const pool of pools) {
    if (chars.length < safeLen) {
      chars.push(pool[secureRandomIndex(pool.length)]);
    }
  }
  while (chars.length < safeLen) {
    chars.push(combined[secureRandomIndex(combined.length)]);
  }

  // Fisher-Yates shuffle using CSPRNG
  for (let i = chars.length - 1; i > 0; i--) {
    const j = secureRandomIndex(i + 1);
    const tmp = chars[i];
    chars[i] = chars[j];
    chars[j] = tmp;
  }
  return chars.join('');
}

export function evaluatePasswordStrength(password) {
  if (!password) {
    return { score: 0, label: 'None', color: 'bg-lavender-200', textColor: 'text-ink-400' };
  }
  let score = 0;
  if (password.length >= 8) score++;
  if (password.length >= 12) score++;
  const classes =
    (/[A-Z]/.test(password) ? 1 : 0) +
    (/[a-z]/.test(password) ? 1 : 0) +
    (/[0-9]/.test(password) ? 1 : 0) +
    (/[^A-Za-z0-9]/.test(password) ? 1 : 0);
  if (classes >= 3) score++;
  if (classes === 4 && password.length >= 10) score++;
  score = Math.min(4, score);

  const meta = {
    0: { label: 'Very weak', color: 'bg-rose-500', textColor: 'text-rose-600' },
    1: { label: 'Weak', color: 'bg-rose-500', textColor: 'text-rose-600' },
    2: { label: 'Fair', color: 'bg-amber-500', textColor: 'text-amber-700' },
    3: { label: 'Strong', color: 'bg-emerald-500', textColor: 'text-emerald-700' },
    4: { label: 'Very strong', color: 'bg-brand-700', textColor: 'text-brand-800' },
  };
  return { score, ...meta[score] };
}
