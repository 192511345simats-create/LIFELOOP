import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  KeyRound,
  Lock,
  Unlock,
  ShieldCheck,
  Plus,
  Search,
  Eye,
  EyeOff,
  Copy,
  Pencil,
  Trash2,
  X,
  RefreshCw,
  AlertCircle,
  CheckCircle2,
  Wand2,
  AlertTriangle,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';
import { evaluatePasswordStrength, generateSecurePassword } from '../utils/passwordTools';

const VAULT_CATEGORIES = [
  { value: 'GENERAL', label: 'General' },
  { value: 'EMAIL', label: 'Email' },
  { value: 'SOCIAL', label: 'Social' },
  { value: 'BANKING', label: 'Banking' },
  { value: 'SHOPPING', label: 'Shopping' },
  { value: 'WORK', label: 'Work' },
  { value: 'EDUCATION', label: 'Education' },
  { value: 'GOVERNMENT', label: 'Government' },
  { value: 'OTHER', label: 'Other' },
];
const CAT_LABELS = Object.fromEntries(VAULT_CATEGORIES.map((c) => [c.value, c.label]));

const EMPTY_CRED = {
  serviceName: '',
  appName: '',
  category: 'GENERAL',
  username: '',
  email: '',
  url: '',
  password: '',
  notes: '',
};

export function VaultPage() {
  const { isAuthenticated } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();

  // Strictly IN-MEMORY unlock state — NEVER persisted to localStorage or sessionStorage
  const [unlockToken, setUnlockToken] = useState('');
  const [unlockExpiresAt, setUnlockExpiresAt] = useState(null);
  const unlockTokenRef = useRef('');
  unlockTokenRef.current = unlockToken;

  const [status, setStatus] = useState(null);
  const [statusLoading, setStatusLoading] = useState(false);
  const [credentials, setCredentials] = useState([]);
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedCategory, setSelectedCategory] = useState('ALL');
  const [feedback, setFeedback] = useState(null);

  // Setup & Unlock forms
  const [masterInput, setMasterInput] = useState('');
  const [confirmMasterInput, setConfirmMasterInput] = useState('');
  const [showMaster, setShowMaster] = useState(false);
  const [authSubmitting, setAuthSubmitting] = useState(false);
  const [authError, setAuthError] = useState('');

  // Revealed secret state (auto-cleared after 30s)
  const [revealed, setRevealed] = useState(null); // { id, data }
  const [showRevealedPwd, setShowRevealedPwd] = useState(false);
  const revealTimerRef = useRef(null);

  // Re-auth modal state (required before reveal / copy / edit)
  const [reauth, setReauth] = useState(null); // { cred, mode: 'view' | 'copy_username' | 'copy_password' | 'edit' }
  const [reauthPassword, setReauthPassword] = useState('');
  const [reauthError, setReauthError] = useState('');
  const [reauthSubmitting, setReauthSubmitting] = useState(false);

  // Add / Edit modal state
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState(EMPTY_CRED);
  const [showFormPwd, setShowFormPwd] = useState(false);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  // Password generator options
  const [genLength, setGenLength] = useState(18);
  const [genSymbols, setGenSymbols] = useState(true);

  // Delete confirmation modal
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const showNotice = useCallback((type, text) => {
    setFeedback({ type, text });
  }, []);

  const clearRevealed = useCallback(() => {
    if (revealTimerRef.current) {
      clearTimeout(revealTimerRef.current);
      revealTimerRef.current = null;
    }
    setRevealed(null);
    setShowRevealedPwd(false);
  }, []);

  useEffect(() => {
    if (!feedback || feedback.type !== 'success') return undefined;
    const t = setTimeout(() => setFeedback(null), 4000);
    return () => clearTimeout(t);
  }, [feedback]);

  const vaultHeaders = useCallback(
    () => (unlockTokenRef.current ? { 'X-Vault-Token': unlockTokenRef.current } : {}),
    []
  );

  const loadVaultData = useCallback(async () => {
    if (!isAuthenticated) return;
    setStatusLoading(true);
    try {
      const s = await api.get('/vault/status', { headers: vaultHeaders() });
      setStatus(s);
      if (s.configured) {
        const list = await api.get('/vault/credentials', { headers: vaultHeaders() });
        setCredentials(Array.isArray(list) ? list : []);
      } else {
        setCredentials([]);
      }
      if (!s.unlocked) {
        setUnlockToken('');
        setUnlockExpiresAt(null);
      } else if (s.unlockExpiresAt) {
        setUnlockExpiresAt(s.unlockExpiresAt);
      }
    } catch (err) {
      showNotice('error', err.message || 'Could not load Password Vault status.');
    } finally {
      setStatusLoading(false);
    }
  }, [isAuthenticated, vaultHeaders, showNotice]);

  useEffect(() => {
    loadVaultData();
  }, [loadVaultData]);

  // Auto-lock when server unlock TTL expires
  useEffect(() => {
    if (!unlockToken || !unlockExpiresAt) return undefined;
    const msLeft = new Date(unlockExpiresAt).getTime() - Date.now();
    if (msLeft <= 0) {
      setUnlockToken('');
      setUnlockExpiresAt(null);
      clearRevealed();
      showNotice('error', 'Password Vault auto-locked after inactivity.');
      return undefined;
    }
    const timer = setTimeout(() => {
      setUnlockToken('');
      setUnlockExpiresAt(null);
      clearRevealed();
      setStatus((prev) => (prev ? { ...prev, unlocked: false } : prev));
      showNotice('error', 'Password Vault auto-locked after inactivity.');
    }, msLeft);
    return () => clearTimeout(timer);
  }, [unlockToken, unlockExpiresAt, clearRevealed, showNotice]);

  // Lock vault cleanly when leaving /vault
  useEffect(() => {
    return () => {
      clearRevealed();
      if (unlockTokenRef.current) {
        api.post('/vault/lock', {}, { headers: { 'X-Vault-Token': unlockTokenRef.current } }).catch(() => {});
      }
    };
  }, [clearRevealed]);

  // Support /vault?action=new quick action once unlocked
  useEffect(() => {
    if (status?.unlocked && searchParams.get('action') === 'new') {
      setEditingId(null);
      setForm(EMPTY_CRED);
      setFormError('');
      setEditorOpen(true);
      const next = new URLSearchParams(searchParams);
      next.delete('action');
      setSearchParams(next, { replace: true });
    }
  }, [status?.unlocked, searchParams, setSearchParams]);

  const handleSetup = async (e) => {
    e.preventDefault();
    setAuthError('');
    if (masterInput.length < 10) {
      setAuthError('Master password must be at least 10 characters long.');
      return;
    }
    if (masterInput !== confirmMasterInput) {
      setAuthError('Master passwords do not match.');
      return;
    }
    setAuthSubmitting(true);
    try {
      const res = await api.post('/vault/setup', { masterPassword: masterInput });
      setUnlockToken(res.unlockToken);
      setUnlockExpiresAt(res.expiresAt);
      setMasterInput('');
      setConfirmMasterInput('');
      setShowMaster(false);
      await loadVaultData();
      showNotice('success', 'Password Vault configured and encrypted with Argon2id + AES-256-GCM.');
    } catch (err) {
      setAuthError(err.message || 'Could not set up the Password Vault.');
    } finally {
      setAuthSubmitting(false);
    }
  };

  const handleUnlock = async (e) => {
    e.preventDefault();
    setAuthError('');
    if (!masterInput) {
      setAuthError('Enter your master password to unlock.');
      return;
    }
    setAuthSubmitting(true);
    try {
      const res = await api.post('/vault/unlock', { masterPassword: masterInput });
      setUnlockToken(res.unlockToken);
      setUnlockExpiresAt(res.expiresAt);
      setMasterInput('');
      setShowMaster(false);
      setStatus((prev) => (prev ? { ...prev, unlocked: true, lockedOut: false } : prev));
      const list = await api.get('/vault/credentials', { headers: { 'X-Vault-Token': res.unlockToken } });
      setCredentials(Array.isArray(list) ? list : []);
      showNotice('success', 'Vault unlocked.');
    } catch (err) {
      setAuthError(err.message || 'Invalid master password.');
      if (err.status === 423) {
        loadVaultData();
      }
    } finally {
      setAuthSubmitting(false);
    }
  };

  const handleLock = async () => {
    clearRevealed();
    setEditorOpen(false);
    setReauth(null);
    const token = unlockToken;
    setUnlockToken('');
    setUnlockExpiresAt(null);
    setStatus((prev) => (prev ? { ...prev, unlocked: false } : prev));
    try {
      await api.post('/vault/lock', {}, { headers: token ? { 'X-Vault-Token': token } : {} });
      showNotice('success', 'Password Vault locked.');
    } catch {
      // Token already cleared locally
    }
  };

  const openAddModal = () => {
    setEditingId(null);
    setForm(EMPTY_CRED);
    setShowFormPwd(false);
    setFormError('');
    setEditorOpen(true);
  };

  const openReauth = (cred, mode) => {
    setReauth({ cred, mode });
    setReauthPassword('');
    setReauthError('');
  };

  const handleReauthSubmit = async (e) => {
    e.preventDefault();
    if (!reauth || !reauthPassword) return;
    setReauthSubmitting(true);
    setReauthError('');
    try {
      const decrypted = await api.post(`/vault/credentials/${reauth.cred.id}/reveal`, {
        masterPassword: reauthPassword,
      });
      setReauthPassword('');

      if (reauth.mode === 'view') {
        clearRevealed();
        setRevealed({ id: decrypted.id, data: decrypted });
        setShowRevealedPwd(true);
        // Auto-hide decrypted secret after 30 seconds
        revealTimerRef.current = setTimeout(() => {
          clearRevealed();
        }, 30000);
      } else if (reauth.mode === 'copy_username') {
        if (!decrypted.username && !decrypted.email) {
          showNotice('error', 'No username or email is stored for this entry.');
        } else {
          await navigator.clipboard.writeText(decrypted.username || decrypted.email);
          showNotice('success', 'Username copied to clipboard.');
        }
      } else if (reauth.mode === 'copy_password') {
        await navigator.clipboard.writeText(decrypted.password);
        showNotice('success', 'Password copied to clipboard. Clear clipboard after pasting.');
      } else if (reauth.mode === 'edit') {
        setEditingId(decrypted.id);
        setForm({
          serviceName: decrypted.serviceName || '',
          appName: decrypted.appName || '',
          category: decrypted.category || 'GENERAL',
          username: decrypted.username || '',
          email: decrypted.email || '',
          url: decrypted.url || '',
          password: decrypted.password || '',
          notes: decrypted.notes || '',
        });
        setShowFormPwd(false);
        setFormError('');
        setEditorOpen(true);
      }
      setReauth(null);
    } catch (err) {
      setReauthError(err.message || 'Invalid master password.');
    } finally {
      setReauthSubmitting(false);
    }
  };

  const handleSaveCredential = async (e) => {
    e.preventDefault();
    if (!form.serviceName.trim()) {
      setFormError('Service or website name is required.');
      return;
    }
    if (!form.password) {
      setFormError('Password is required.');
      return;
    }
    setSaving(true);
    setFormError('');
    try {
      const payload = {
        serviceName: form.serviceName.trim(),
        appName: form.appName.trim() || null,
        category: form.category,
        username: form.username.trim() || null,
        email: form.email.trim() || null,
        url: form.url.trim() || null,
        password: form.password,
        notes: form.notes.trim() || null,
      };
      if (editingId !== null) {
        await api.put(`/vault/credentials/${editingId}`, payload, { headers: vaultHeaders() });
        showNotice('success', 'Credential updated and re-encrypted.');
      } else {
        await api.post('/vault/credentials', payload, { headers: vaultHeaders() });
        showNotice('success', 'Credential encrypted and saved to your vault.');
      }
      setEditorOpen(false);
      setEditingId(null);
      setForm(EMPTY_CRED);
      clearRevealed();
      await loadVaultData();
    } catch (err) {
      setFormError(err.message || 'Could not save credential.');
      if (err.status === 423) {
        setUnlockToken('');
        setStatus((prev) => (prev ? { ...prev, unlocked: false } : prev));
      }
    } finally {
      setSaving(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await api.delete(`/vault/credentials/${deleteTarget.id}`, { headers: vaultHeaders() });
      clearRevealed();
      setDeleteTarget(null);
      await loadVaultData();
      showNotice('success', 'Credential permanently deleted.');
    } catch (err) {
      showNotice('error', err.message || 'Could not delete credential.');
    } finally {
      setDeleting(false);
    }
  };

  const handleGenerate = () => {
    const pwd = generateSecurePassword({
      length: genLength,
      uppercase: true,
      lowercase: true,
      digits: true,
      symbols: genSymbols,
    });
    setForm((prev) => ({ ...prev, password: pwd }));
    setShowFormPwd(true);
  };

  const filteredCreds = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return credentials.filter((c) => {
      if (selectedCategory !== 'ALL' && c.category !== selectedCategory) return false;
      if (!q) return true;
      return (
        c.serviceName.toLowerCase().includes(q) ||
        (c.appName || '').toLowerCase().includes(q) ||
        (CAT_LABELS[c.category] || '').toLowerCase().includes(q)
      );
    });
  }, [credentials, searchQuery, selectedCategory]);

  const masterStrength = evaluatePasswordStrength(masterInput);
  const formPwdStrength = evaluatePasswordStrength(form.password);

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <KeyRound className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Password Vault</h1>
            <p className="mt-1 text-sm text-ink-500">
              Separate AES-256-GCM encrypted vault protected by your own master password.
            </p>
          </div>
        </div>

        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <Lock className="h-8 w-8 text-brand-700 mb-3" />
          <h2 className="text-base font-semibold text-ink-900">Sign in to access your vault</h2>
          <p className="mt-1.5 max-w-sm text-sm text-ink-500">
            Credentials are isolated per account, encrypted with Argon2id + AES-256-GCM, and never exposed in plaintext.
          </p>
          <div className="mt-5 flex gap-3">
            <Link to="/login" className="btn-primary">Sign in</Link>
            <Link to="/register" className="btn-secondary">Create free account</Link>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="space-y-6 animate-fade-in">
      {/* Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <KeyRound className="h-6 w-6" />
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2.5">
              <h1 className="text-2xl font-bold tracking-tight text-ink-900">Password Vault</h1>
              {status?.configured && (
                <span
                  className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                    status.unlocked
                      ? 'bg-emerald-50 text-emerald-800 border border-emerald-200'
                      : 'bg-lavender-100 text-brand-800'
                  }`}
                >
                  {status.unlocked ? <Unlock className="h-3 w-3" /> : <Lock className="h-3 w-3" />}
                  {status.unlocked ? 'Unlocked' : 'Locked'}
                </span>
              )}
            </div>
            <p className="mt-1 text-sm text-ink-500">
              Argon2id key derivation • AES-256-GCM authenticated encryption • Re-authentication required to reveal.
            </p>
          </div>
        </div>

        {status?.configured && status.unlocked && (
          <div className="flex items-center gap-2 self-start sm:self-auto">
            <button type="button" onClick={handleLock} className="btn-secondary py-2 text-xs">
              <Lock className="h-3.5 w-3.5" />
              Lock Vault
            </button>
            <button type="button" onClick={openAddModal} className="btn-primary py-2 text-xs">
              <Plus className="h-4 w-4" />
              Add Credential
            </button>
          </div>
        )}
      </div>

      {/* Feedback Banner */}
      {feedback && (
        <div
          role={feedback.type === 'error' ? 'alert' : 'status'}
          className={`flex items-center justify-between gap-3 rounded-xl border px-4 py-3 text-sm ${
            feedback.type === 'success'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          <div className="flex items-center gap-2.5">
            {feedback.type === 'success' ? (
              <CheckCircle2 className="h-4 w-4 shrink-0" />
            ) : (
              <AlertCircle className="h-4 w-4 shrink-0" />
            )}
            <span>{feedback.text}</span>
          </div>
          <button
            type="button"
            onClick={() => setFeedback(null)}
            className="rounded-lg p-1 hover:bg-black/5"
            aria-label="Dismiss"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {statusLoading && !status ? (
        <div className="surface-card">
          <LifeLoopLoader label="Checking vault security status…" />
        </div>
      ) : !status?.configured ? (
        /* Master Password Setup Screen */
        <div className="surface-card mx-auto max-w-lg p-6 sm:p-8 shadow-card space-y-5">
          <div className="flex items-center gap-3">
            <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-brand-700 text-white">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <h2 className="text-lg font-bold text-ink-900">Set up your Master Password</h2>
              <p className="text-xs text-ink-500">Separate from your LIFELOOP login password.</p>
            </div>
          </div>

          <div className="rounded-xl border border-lavender-200 bg-lavender-50 p-3.5 text-xs text-ink-600 leading-relaxed">
            Your master password derives your unique AES-256-GCM encryption key via <strong>Argon2id</strong>. LIFELOOP never stores your master password in plaintext or browser storage. Choose a strong password you will remember.
          </div>

          {authError && (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700" role="alert">
              {authError}
            </div>
          )}

          <form onSubmit={handleSetup} className="space-y-4">
            <div>
              <label htmlFor="vault-setup-master" className="block text-sm font-medium text-ink-700 mb-1.5">
                Master password (min. 10 characters)
              </label>
              <div className="relative">
                <input
                  id="vault-setup-master"
                  type={showMaster ? 'text' : 'password'}
                  required
                  minLength={10}
                  autoComplete="new-password"
                  value={masterInput}
                  onChange={(e) => setMasterInput(e.target.value)}
                  className="input-field pr-11"
                  placeholder="Create a strong master password"
                />
                <button
                  type="button"
                  onClick={() => setShowMaster((p) => !p)}
                  className="absolute right-2.5 top-1/2 -translate-y-1/2 p-1.5 text-ink-400 hover:text-ink-700"
                  aria-label={showMaster ? 'Hide master password' : 'Show master password'}
                >
                  {showMaster ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                </button>
              </div>
              <StrengthMeter strength={masterStrength} />
            </div>

            <div>
              <label htmlFor="vault-setup-confirm" className="block text-sm font-medium text-ink-700 mb-1.5">
                Confirm master password
              </label>
              <input
                id="vault-setup-confirm"
                type={showMaster ? 'text' : 'password'}
                required
                autoComplete="new-password"
                value={confirmMasterInput}
                onChange={(e) => setConfirmMasterInput(e.target.value)}
                className="input-field"
                placeholder="Re-enter your master password"
              />
            </div>

            <button type="submit" disabled={authSubmitting} className="btn-primary w-full py-3">
              {authSubmitting ? 'Deriving encryption key…' : 'Create Encrypted Vault'}
            </button>
          </form>
        </div>
      ) : !status?.unlocked ? (
        /* Unlock Screen */
        <div className="surface-card mx-auto max-w-md p-6 sm:p-8 shadow-card space-y-5">
          <div className="flex flex-col items-center text-center">
            <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 mb-3">
              <Lock className="h-6 w-6" />
            </div>
            <h2 className="text-lg font-bold text-ink-900">Your Vault is Locked</h2>
            <p className="mt-1 text-xs text-ink-500">
              {status.credentialCount} encrypted {status.credentialCount === 1 ? 'credential' : 'credentials'} protected.
              {status.reusedPasswordCount > 0 && ` • ${status.reusedPasswordCount} reused password group(s) detected.`}
            </p>
          </div>

          {status.lockedOut && (
            <div className="rounded-xl border border-amber-200 bg-amber-50 px-3.5 py-2.5 text-xs text-amber-800" role="alert">
              Too many failed unlock attempts. Vault is temporarily locked.
            </div>
          )}

          {authError && (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700" role="alert">
              {authError}
            </div>
          )}

          <form onSubmit={handleUnlock} className="space-y-4">
            <div className="relative">
              <label htmlFor="vault-unlock-master" className="sr-only">Master password</label>
              <input
                id="vault-unlock-master"
                type={showMaster ? 'text' : 'password'}
                required
                autoComplete="off"
                disabled={status.lockedOut}
                value={masterInput}
                onChange={(e) => setMasterInput(e.target.value)}
                className="input-field pr-11"
                placeholder="Enter your master password"
              />
              <button
                type="button"
                onClick={() => setShowMaster((p) => !p)}
                className="absolute right-2.5 top-1/2 -translate-y-1/2 p-1.5 text-ink-400 hover:text-ink-700"
                aria-label={showMaster ? 'Hide master password' : 'Show master password'}
              >
                {showMaster ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
              </button>
            </div>
            <button type="submit" disabled={authSubmitting || status.lockedOut} className="btn-primary w-full py-3">
              {authSubmitting ? 'Unlocking…' : 'Unlock Vault'}
            </button>
          </form>

          <p className="text-center text-[11px] text-ink-400">
            Auto-locks after {status.unlockTtlMinutes || 5} minutes of inactivity or when you leave this page.
          </p>
        </div>
      ) : (
        /* Unlocked Credential List & Search */
        <>
          {/* Summary Bar */}
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div className="surface-card p-4">
              <p className="text-xs font-medium text-ink-500">Saved credentials</p>
              <p className="mt-1 text-2xl font-bold text-ink-900">{credentials.length}</p>
            </div>
            <div className="surface-card p-4">
              <p className="text-xs font-medium text-ink-500">Reused password groups</p>
              <p className={`mt-1 text-2xl font-bold ${status.reusedPasswordCount > 0 ? 'text-amber-600' : 'text-emerald-700'}`}>
                {status.reusedPasswordCount || 0}
              </p>
            </div>
            <div className="surface-card p-4 flex items-center justify-between">
              <div>
                <p className="text-xs font-medium text-ink-500">Protection</p>
                <p className="mt-1 text-sm font-semibold text-brand-800">AES-256-GCM</p>
              </div>
              <button
                type="button"
                onClick={loadVaultData}
                className="btn-ghost p-2"
                aria-label="Refresh vault"
                title="Refresh"
              >
                <RefreshCw className={`h-4 w-4 ${statusLoading ? 'animate-spin' : ''}`} />
              </button>
            </div>
          </div>

          {/* Search & Category Pills */}
          <div className="surface-card p-4 space-y-3">
            <div className="relative">
              <Search className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-400" />
              <input
                type="search"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Search saved websites, apps, or categories…"
                className="input-field pl-10 py-2"
              />
            </div>
            <div className="flex flex-wrap gap-1.5">
              <button
                type="button"
                onClick={() => setSelectedCategory('ALL')}
                className={`rounded-full px-3 py-1 text-xs font-medium ${
                  selectedCategory === 'ALL'
                    ? 'bg-brand-700 text-white'
                    : 'bg-lavender-100 text-ink-600 hover:bg-lavender-200/70'
                }`}
              >
                All
              </button>
              {VAULT_CATEGORIES.map((c) => (
                <button
                  key={c.value}
                  type="button"
                  onClick={() => setSelectedCategory(c.value)}
                  className={`rounded-full px-3 py-1 text-xs font-medium ${
                    selectedCategory === c.value
                      ? 'bg-brand-700 text-white'
                      : 'bg-lavender-100 text-ink-600 hover:bg-lavender-200/70'
                  }`}
                >
                  {c.label}
                </button>
              ))}
            </div>
          </div>

          {/* Credential Cards */}
          {filteredCreds.length === 0 ? (
            <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
              <KeyRound className="h-7 w-7 text-ink-400 mb-2" />
              <p className="text-base font-semibold text-ink-900">
                {credentials.length === 0 ? 'No credentials saved yet' : 'No matching entries found'}
              </p>
              <p className="mt-1 max-w-sm text-sm text-ink-500">
                {credentials.length === 0
                  ? 'Store your website and app logins securely with AES-256-GCM encryption.'
                  : 'Try another search query or category filter.'}
              </p>
              {credentials.length === 0 && (
                <button type="button" onClick={openAddModal} className="btn-primary mt-4 text-xs py-2">
                  <Plus className="h-4 w-4" />
                  Add your first credential
                </button>
              )}
            </div>
          ) : (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
              {filteredCreds.map((cred) => {
                const isRevealed = revealed?.id === cred.id;
                const strengthMeta = evaluatePasswordStrengthByScore(cred.passwordStrength);
                return (
                  <article key={cred.id} className="surface-card p-5 space-y-3.5">
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <h3 className="text-base font-semibold text-ink-900 truncate">
                            {cred.serviceName}
                          </h3>
                          <span className="badge-soft text-[10px] py-0.5">
                            {CAT_LABELS[cred.category] || cred.category}
                          </span>
                          {cred.reusedPassword && (
                            <span className="inline-flex items-center gap-1 rounded-full bg-amber-50 border border-amber-200 px-2 py-0.5 text-[10px] font-semibold text-amber-800">
                              <AlertTriangle className="h-2.5 w-2.5" />
                              Reused
                            </span>
                          )}
                        </div>
                        {cred.appName && (
                          <p className="text-xs text-ink-500 truncate mt-0.5">{cred.appName}</p>
                        )}
                      </div>
                      <span className={`text-[11px] font-semibold shrink-0 ${strengthMeta.textColor}`}>
                        {strengthMeta.label}
                      </span>
                    </div>

                    {/* Masked or Temporarily Revealed Fields */}
                    {isRevealed ? (
                      <div className="space-y-2 rounded-xl border border-brand-200 bg-lavender-50/70 p-3 text-xs">
                        {revealed.data.username && (
                          <div className="flex items-center justify-between gap-2">
                            <span className="text-ink-500">Username:</span>
                            <span className="font-mono text-ink-900 truncate">{revealed.data.username}</span>
                          </div>
                        )}
                        {revealed.data.email && (
                          <div className="flex items-center justify-between gap-2">
                            <span className="text-ink-500">Email:</span>
                            <span className="font-mono text-ink-900 truncate">{revealed.data.email}</span>
                          </div>
                        )}
                        {revealed.data.url && (
                          <div className="flex items-center justify-between gap-2">
                            <span className="text-ink-500">URL:</span>
                            <span className="text-brand-700 truncate">{revealed.data.url}</span>
                          </div>
                        )}
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-ink-500">Password:</span>
                          <div className="flex items-center gap-1.5 min-w-0">
                            <span className="font-mono font-semibold text-ink-900 truncate">
                              {showRevealedPwd ? revealed.data.password : '••••••••••••'}
                            </span>
                            <button
                              type="button"
                              onClick={() => setShowRevealedPwd((p) => !p)}
                              className="p-1 text-ink-500 hover:text-brand-700"
                              aria-label={showRevealedPwd ? 'Hide password' : 'Show password'}
                            >
                              {showRevealedPwd ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                            </button>
                          </div>
                        </div>
                        {revealed.data.notes && (
                          <p className="border-t border-lavender-200 pt-1.5 text-ink-600 whitespace-pre-wrap">
                            {revealed.data.notes}
                          </p>
                        )}
                        <div className="flex justify-end pt-1">
                          <button
                            type="button"
                            onClick={clearRevealed}
                            className="text-[11px] font-semibold text-brand-700 hover:text-brand-900"
                          >
                            Hide now
                          </button>
                        </div>
                      </div>
                    ) : (
                      <div className="rounded-xl bg-lavender-50/70 px-3 py-2.5 text-xs text-ink-500 flex items-center justify-between">
                        <span>Encrypted fields hidden</span>
                        <span className="font-mono tracking-widest text-ink-400">••••••••</span>
                      </div>
                    )}

                    {/* Action Bar (all reveals/copies enforce master-password re-auth) */}
                    <div className="flex flex-wrap items-center justify-between gap-2 border-t border-lavender-100 pt-3">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => openReauth(cred, 'view')}
                          className="btn-secondary py-1.5 px-2.5 text-[11px]"
                        >
                          <Eye className="h-3.5 w-3.5" />
                          Reveal
                        </button>
                        {(cred.hasUsername || cred.hasEmail) && (
                          <button
                            type="button"
                            onClick={() => openReauth(cred, 'copy_username')}
                            className="btn-ghost py-1.5 px-2 text-[11px]"
                          >
                            <Copy className="h-3.5 w-3.5" />
                            User
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => openReauth(cred, 'copy_password')}
                          className="btn-ghost py-1.5 px-2 text-[11px]"
                        >
                          <Copy className="h-3.5 w-3.5" />
                          Password
                        </button>
                      </div>

                      <div className="flex items-center gap-0.5">
                        <button
                          type="button"
                          onClick={() => openReauth(cred, 'edit')}
                          className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                          aria-label="Edit credential"
                        >
                          <Pencil className="h-4 w-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => setDeleteTarget(cred)}
                          className="rounded-lg p-1.5 text-ink-500 hover:bg-rose-50 hover:text-rose-600"
                          aria-label="Delete credential"
                        >
                          <Trash2 className="h-4 w-4" />
                        </button>
                      </div>
                    </div>
                  </article>
                );
              })}
            </div>
          )}
        </>
      )}

      {/* Re-authentication Modal */}
      {reauth && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]"
          role="dialog"
          aria-modal="true"
        >
          <div className="surface-card w-full max-w-sm p-6 shadow-float animate-fade-in space-y-4">
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold text-ink-900">Confirm master password</h2>
              <button
                type="button"
                onClick={() => setReauth(null)}
                className="rounded-lg p-1 text-ink-500 hover:bg-lavender-100"
                aria-label="Close"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <p className="text-xs text-ink-500">
              Re-enter your master password to securely decrypt <strong>{reauth.cred.serviceName}</strong>.
            </p>
            {reauthError && (
              <p className="rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-700" role="alert">
                {reauthError}
              </p>
            )}
            <form onSubmit={handleReauthSubmit} className="space-y-3">
              <input
                type="password"
                required
                autoFocus
                autoComplete="off"
                value={reauthPassword}
                onChange={(e) => setReauthPassword(e.target.value)}
                placeholder="Master password"
                className="input-field"
              />
              <div className="flex justify-end gap-2">
                <button type="button" onClick={() => setReauth(null)} className="btn-secondary py-2 text-xs">
                  Cancel
                </button>
                <button type="submit" disabled={reauthSubmitting} className="btn-primary py-2 text-xs">
                  {reauthSubmitting ? 'Verifying…' : 'Verify & Continue'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Add / Edit Credential Modal */}
      {editorOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]"
          role="dialog"
          aria-modal="true"
        >
          <div className="surface-card w-full max-w-lg max-h-[92vh] overflow-y-auto p-6 shadow-float animate-fade-in">
            <div className="flex items-center justify-between border-b border-lavender-100 pb-3">
              <h2 className="text-lg font-bold text-ink-900">
                {editingId !== null ? 'Edit credential' : 'Add credential'}
              </h2>
              <button
                type="button"
                onClick={() => !saving && setEditorOpen(false)}
                className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100"
                aria-label="Close"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            {formError && (
              <div className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700" role="alert">
                {formError}
              </div>
            )}

            <form onSubmit={handleSaveCredential} className="mt-4 space-y-3.5">
              <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Website / Service *</label>
                  <input
                    type="text"
                    required
                    value={form.serviceName}
                    onChange={(e) => setForm((p) => ({ ...p, serviceName: e.target.value }))}
                    placeholder="e.g., GitHub"
                    className="input-field"
                  />
                </div>
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">App name</label>
                  <input
                    type="text"
                    value={form.appName}
                    onChange={(e) => setForm((p) => ({ ...p, appName: e.target.value }))}
                    placeholder="Optional"
                    className="input-field"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Category</label>
                  <select
                    value={form.category}
                    onChange={(e) => setForm((p) => ({ ...p, category: e.target.value }))}
                    className="input-field"
                  >
                    {VAULT_CATEGORIES.map((c) => (
                      <option key={c.value} value={c.value}>{c.label}</option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Website URL</label>
                  <input
                    type="text"
                    value={form.url}
                    onChange={(e) => setForm((p) => ({ ...p, url: e.target.value }))}
                    placeholder="https://…"
                    className="input-field"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Username</label>
                  <input
                    type="text"
                    autoComplete="off"
                    value={form.username}
                    onChange={(e) => setForm((p) => ({ ...p, username: e.target.value }))}
                    placeholder="Encrypted at rest"
                    className="input-field"
                  />
                </div>
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Registered email</label>
                  <input
                    type="email"
                    autoComplete="off"
                    value={form.email}
                    onChange={(e) => setForm((p) => ({ ...p, email: e.target.value }))}
                    placeholder="Encrypted at rest"
                    className="input-field"
                  />
                </div>
              </div>

              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Password *</label>
                <div className="relative">
                  <input
                    type={showFormPwd ? 'text' : 'password'}
                    required
                    autoComplete="new-password"
                    value={form.password}
                    onChange={(e) => setForm((p) => ({ ...p, password: e.target.value }))}
                    placeholder="Encrypted with AES-256-GCM"
                    className="input-field pr-11 font-mono"
                  />
                  <button
                    type="button"
                    onClick={() => setShowFormPwd((p) => !p)}
                    className="absolute right-2.5 top-1/2 -translate-y-1/2 p-1.5 text-ink-400 hover:text-ink-700"
                    aria-label={showFormPwd ? 'Hide password' : 'Show password'}
                  >
                    {showFormPwd ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                  </button>
                </div>
                <StrengthMeter strength={formPwdStrength} />

                {/* CSPRNG Password Generator */}
                <div className="mt-2 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-lavender-200 bg-lavender-50/70 px-3 py-2">
                  <div className="flex items-center gap-3 text-[11px] text-ink-600">
                    <label className="inline-flex items-center gap-1.5">
                      <span>Len: {genLength}</span>
                      <input
                        type="range"
                        min={12}
                        max={36}
                        value={genLength}
                        onChange={(e) => setGenLength(Number(e.target.value))}
                        className="w-20 accent-brand-700"
                      />
                    </label>
                    <label className="inline-flex items-center gap-1 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={genSymbols}
                        onChange={(e) => setGenSymbols(e.target.checked)}
                        className="rounded border-lavender-300 text-brand-700"
                      />
                      Symbols
                    </label>
                  </div>
                  <button type="button" onClick={handleGenerate} className="inline-flex items-center gap-1 text-xs font-semibold text-brand-700 hover:text-brand-900">
                    <Wand2 className="h-3.5 w-3.5" />
                    Generate
                  </button>
                </div>
              </div>

              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Private notes</label>
                <textarea
                  rows={2}
                  value={form.notes}
                  onChange={(e) => setForm((p) => ({ ...p, notes: e.target.value }))}
                  placeholder="Optional recovery hint or notes (encrypted)"
                  className="input-field resize-y"
                />
              </div>

              <div className="flex justify-end gap-2.5 border-t border-lavender-100 pt-4">
                <button type="button" onClick={() => setEditorOpen(false)} disabled={saving} className="btn-secondary">
                  Cancel
                </button>
                <button type="submit" disabled={saving} className="btn-primary">
                  {saving ? 'Encrypting…' : editingId !== null ? 'Update Credential' : 'Save Encrypted'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Delete Confirmation Modal */}
      {deleteTarget && (
        <div
          className="fixed inset-0 z-[60] flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]"
          role="alertdialog"
          aria-modal="true"
        >
          <div className="surface-card w-full max-w-sm p-6 shadow-float animate-fade-in">
            <h2 className="text-base font-bold text-ink-900">Delete credential?</h2>
            <p className="mt-2 text-sm text-ink-600">
              Permanently remove <strong>{deleteTarget.serviceName}</strong> from your encrypted vault?
            </p>
            <div className="mt-5 flex justify-end gap-2">
              <button type="button" onClick={() => setDeleteTarget(null)} disabled={deleting} className="btn-secondary py-2 text-xs">
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmDelete}
                disabled={deleting}
                className="rounded-xl bg-rose-600 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-700 disabled:opacity-50"
              >
                {deleting ? 'Deleting…' : 'Delete'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function StrengthMeter({ strength }) {
  return (
    <div className="mt-2 space-y-1">
      <div className="grid grid-cols-4 gap-1">
        {[1, 2, 3, 4].map((level) => (
          <div
            key={level}
            className={`h-1.5 rounded-full transition-colors ${
              strength.score >= level ? strength.color : 'bg-lavender-200'
            }`}
          />
        ))}
      </div>
      <p className={`text-[11px] font-medium ${strength.textColor}`}>
        Strength: {strength.label}
      </p>
    </div>
  );
}

function evaluatePasswordStrengthByScore(score) {
  switch (score) {
    case 4:
      return { label: 'Very strong', textColor: 'text-brand-800' };
    case 3:
      return { label: 'Strong', textColor: 'text-emerald-700' };
    case 2:
      return { label: 'Fair', textColor: 'text-amber-700' };
    default:
      return { label: 'Weak', textColor: 'text-rose-600' };
  }
}
