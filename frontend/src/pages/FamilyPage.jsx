import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Users,
  Plus,
  Mail,
  ShieldCheck,
  Trash2,
  LogOut,
  Check,
  X,
  Copy,
  BellRing,
  Lock,
  History,
  RefreshCw,
  AlertCircle,
  CheckCircle2,
  UserPlus,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';

export function FamilyPage() {
  const { isAuthenticated, user } = useAuth();
  const [households, setHouseholds] = useState([]);
  const [selectedId, setSelectedId] = useState(null);
  const [detail, setDetail] = useState(null);
  const [pendingInvites, setPendingInvites] = useState([]);
  const [myReminders, setMyReminders] = useState([]);

  const [loading, setLoading] = useState(false);
  const [feedback, setFeedback] = useState(null);

  // Create Household form
  const [createOpen, setCreateOpen] = useState(false);
  const [hhForm, setHhForm] = useState({ name: '', description: '' });

  // Invite form + one-time generated token
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteRole, setInviteRole] = useState('MEMBER');
  const [lastToken, setLastToken] = useState('');
  const [tokenInput, setTokenInput] = useState('');

  // Share reminder form
  const [shareReminderId, setShareReminderId] = useState('');
  const [shareAssigneeId, setShareAssigneeId] = useState('');

  const showNotice = useCallback((type, text) => setFeedback({ type, text }), []);

  const loadHouseholds = useCallback(async () => {
    if (!isAuthenticated) return;
    setLoading(true);
    try {
      const [hList, invList, remList] = await Promise.all([
        api.get('/family/households'),
        api.get('/family/invitations/pending'),
        api.get('/reminders').catch(() => []),
      ]);
      const list = Array.isArray(hList) ? hList : [];
      setHouseholds(list);
      setPendingInvites(Array.isArray(invList) ? invList : []);
      setMyReminders(Array.isArray(remList) ? remList : []);
      setSelectedId((prev) => {
        if (prev && list.some((h) => h.id === prev)) return prev;
        return list[0]?.id || null;
      });
    } catch (err) {
      showNotice('error', err.message || 'Could not load family households.');
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated, showNotice]);

  const loadDetail = useCallback(async (hhId) => {
    if (!isAuthenticated || !hhId) {
      setDetail(null);
      return;
    }
    try {
      const d = await api.get(`/family/households/${hhId}`);
      setDetail(d);
    } catch (err) {
      showNotice('error', err.message || 'Could not load household details.');
    }
  }, [isAuthenticated, showNotice]);

  useEffect(() => {
    loadHouseholds();
  }, [loadHouseholds]);

  useEffect(() => {
    if (selectedId) loadDetail(selectedId);
    else setDetail(null);
  }, [selectedId, loadDetail]);

  const handleCreateHousehold = async (e) => {
    e.preventDefault();
    try {
      const created = await api.post('/family/households', {
        name: hhForm.name.trim(),
        description: hhForm.description.trim() || null,
        currency: 'INR',
      });
      setHhForm({ name: '', description: '' });
      setCreateOpen(false);
      await loadHouseholds();
      setSelectedId(created.id);
      showNotice('success', `Household "${created.name}" created.`);
    } catch (err) {
      showNotice('error', err.message || 'Could not create household.');
    }
  };

  const handleInvite = async (e) => {
    e.preventDefault();
    if (!selectedId) return;
    setLastToken('');
    try {
      const res = await api.post(`/family/households/${selectedId}/invitations`, {
        email: inviteEmail.trim(),
        role: inviteRole,
      });
      setInviteEmail('');
      setLastToken(res.inviteToken || '');
      await loadDetail(selectedId);
      showNotice('success', `Invitation created for ${res.invitation.invitedEmail}. Share the one-time token or have them accept in their Family inbox.`);
    } catch (err) {
      showNotice('error', err.message || 'Could not send invitation.');
    }
  };

  const handleAcceptToken = async (e) => {
    e.preventDefault();
    if (!tokenInput.trim()) return;
    try {
      const hh = await api.post('/family/invitations/accept', { token: tokenInput.trim() });
      setTokenInput('');
      await loadHouseholds();
      setSelectedId(hh.id);
      showNotice('success', `Joined household "${hh.name}"!`);
    } catch (err) {
      showNotice('error', err.message || 'Invalid or expired token.');
    }
  };

  const handleRespondInvite = async (invId, accept) => {
    try {
      const res = await api.post(`/family/invitations/${invId}/${accept ? 'accept' : 'reject'}`, {});
      await loadHouseholds();
      if (accept && res?.id) setSelectedId(res.id);
      showNotice('success', accept ? `Joined "${res.name}"!` : 'Invitation declined.');
    } catch (err) {
      showNotice('error', err.message || 'Could not respond to invitation.');
    }
  };

  const handleRevokeInvite = async (invId) => {
    if (!selectedId) return;
    try {
      await api.delete(`/family/households/${selectedId}/invitations/${invId}`);
      await loadDetail(selectedId);
      showNotice('success', 'Invitation revoked.');
    } catch (err) {
      showNotice('error', err.message || 'Could not revoke invitation.');
    }
  };

  const handleChangeRole = async (memberUserId, role) => {
    if (!selectedId) return;
    try {
      await api.put(`/family/households/${selectedId}/members/${memberUserId}/role`, { role });
      await loadDetail(selectedId);
      showNotice('success', 'Member role updated.');
    } catch (err) {
      showNotice('error', err.message || 'Could not change role.');
    }
  };

  const handleRemoveMember = async (m) => {
    if (!selectedId || !window.confirm(`Remove ${m.fullName} from this household?`)) return;
    try {
      await api.delete(`/family/households/${selectedId}/members/${m.userId}`);
      await loadDetail(selectedId);
      showNotice('success', `Removed ${m.fullName}.`);
    } catch (err) {
      showNotice('error', err.message || 'Could not remove member.');
    }
  };

  const handleLeave = async () => {
    if (!selectedId || !window.confirm('Leave this household? You will lose access to shared records.')) return;
    try {
      await api.post(`/family/households/${selectedId}/leave`, {});
      setSelectedId(null);
      await loadHouseholds();
      showNotice('success', 'You left the household.');
    } catch (err) {
      showNotice('error', err.message || 'Could not leave household.');
    }
  };

  const handleShareReminder = async (e) => {
    e.preventDefault();
    if (!selectedId || !shareReminderId) return;
    try {
      await api.post(`/family/households/${selectedId}/reminders/share`, {
        reminderId: Number(shareReminderId),
        assignedToUserId: shareAssigneeId ? Number(shareAssigneeId) : null,
      });
      setShareReminderId('');
      setShareAssigneeId('');
      await loadDetail(selectedId);
      showNotice('success', 'Reminder shared with household.');
    } catch (err) {
      showNotice('error', err.message || 'Could not share reminder.');
    }
  };

  const handleUnshareReminder = async (reminderId) => {
    if (!selectedId) return;
    try {
      await api.delete(`/family/households/${selectedId}/reminders/${reminderId}`);
      await loadDetail(selectedId);
      showNotice('success', 'Reminder unshared.');
    } catch (err) {
      showNotice('error', err.message || 'Could not unshare reminder.');
    }
  };

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Users className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Family</h1>
            <p className="mt-1 text-sm text-ink-500">Share selected household assets, bills, and reminders securely.</p>
          </div>
        </div>
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <Lock className="h-8 w-8 text-brand-700 mb-3" />
          <h2 className="text-base font-semibold text-ink-900">Sign in to manage your family household</h2>
          <p className="mt-1.5 max-w-sm text-sm text-ink-500">Private notes, Password Vault, money records, and encrypted documents are never shared automatically.</p>
          <div className="mt-5 flex gap-3">
            <Link to="/login" className="btn-primary">Sign in</Link>
            <Link to="/register" className="btn-secondary">Create free account</Link>
          </div>
        </div>
      </div>
    );
  }

  const myRole = detail?.household?.myRole;
  const isAdminOrOwner = myRole === 'OWNER' || myRole === 'ADMIN';
  const isOwner = myRole === 'OWNER';

  return (
    <div className="space-y-6 animate-fade-in">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Users className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Family</h1>
            <p className="mt-1 text-sm text-ink-500">
              Create households, invite members with hashed one-time tokens, and explicitly share tasks &amp; reminders.
            </p>
          </div>
        </div>
        <div className="flex items-center gap-2">
          <button type="button" onClick={loadHouseholds} disabled={loading} className="btn-secondary py-2 px-2.5" aria-label="Refresh">
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          <button type="button" onClick={() => setCreateOpen(true)} className="btn-primary py-2 px-4 text-xs sm:text-sm">
            <Plus className="h-4 w-4" />
            Create Household
          </button>
        </div>
      </div>

      {feedback && (
        <div
          role={feedback.type === 'error' ? 'alert' : 'status'}
          className={`flex items-center justify-between gap-2 rounded-xl border px-4 py-3 text-sm ${
            feedback.type === 'success' ? 'border-emerald-200 bg-emerald-50 text-emerald-800' : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          <div className="flex items-center gap-2">
            {feedback.type === 'success' ? <CheckCircle2 className="h-4 w-4 shrink-0" /> : <AlertCircle className="h-4 w-4 shrink-0" />}
            <span>{feedback.text}</span>
          </div>
          <button type="button" onClick={() => setFeedback(null)} className="p-1"><X className="h-4 w-4" /></button>
        </div>
      )}

      {/* Privacy Guarantee Notice */}
      <div className="flex items-start gap-2.5 rounded-xl border border-lavender-200 bg-lavender-50/70 px-4 py-3 text-xs text-ink-600">
        <ShieldCheck className="h-4 w-4 text-brand-700 shrink-0 mt-0.5" />
        <span>
          <strong>Strict privacy boundary:</strong> Joining a household never grants access to anyone&apos;s private My Memory notes, Password Vault, personal Money records, or encrypted Documents. Only explicitly shared items are visible.
        </span>
      </div>

      {/* Pending Invitations Inbox + Token Join */}
      {(pendingInvites.length > 0 || households.length === 0) && (
        <section className="surface-card p-5 space-y-4">
          <h2 className="text-sm font-semibold text-ink-900 flex items-center gap-2">
            <Mail className="h-4 w-4 text-brand-700" />
            Invitations for {user?.email}
          </h2>
          {pendingInvites.map((inv) => (
            <div key={inv.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-brand-200 bg-lavender-50/50 p-3.5 text-xs">
              <div>
                <p className="font-semibold text-ink-900">{inv.householdName}</p>
                <p className="text-ink-500">Invited by {inv.invitedByName} as <strong>{inv.role}</strong></p>
              </div>
              <div className="flex gap-2">
                <button type="button" onClick={() => handleRespondInvite(inv.id, true)} className="btn-primary py-1.5 px-3 text-xs"><Check className="h-3.5 w-3.5" /> Accept</button>
                <button type="button" onClick={() => handleRespondInvite(inv.id, false)} className="btn-secondary py-1.5 px-3 text-xs">Decline</button>
              </div>
            </div>
          ))}
          <form onSubmit={handleAcceptToken} className="flex flex-wrap gap-2">
            <input value={tokenInput} onChange={(e) => setTokenInput(e.target.value)} placeholder="Paste an invite token to join a household…" className="input-field py-2 text-xs flex-1 min-w-[220px]" />
            <button type="submit" className="btn-secondary py-2 px-3.5 text-xs">Join with token</button>
          </form>
        </section>
      )}

      {loading && households.length === 0 ? (
        <LifeLoopLoader label="Loading households…" />
      ) : households.length === 0 ? (
        <div className="surface-card p-10 text-center space-y-2">
          <h3 className="text-sm font-semibold text-ink-900">No family households yet</h3>
          <p className="text-xs text-ink-500 max-w-md mx-auto">Create a household to share appliance warranties, recurring bills, chores, and reminders with family members.</p>
          <button type="button" onClick={() => setCreateOpen(true)} className="btn-primary mt-3 py-2 px-4 text-xs"><Plus className="h-3.5 w-3.5" /> Create Household</button>
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
          {/* Household selector */}
          <div className="space-y-2.5">
            <p className="text-xs font-semibold uppercase tracking-wider text-ink-400 px-1">Your households</p>
            {households.map((h) => (
              <button
                key={h.id}
                type="button"
                onClick={() => { setSelectedId(h.id); setLastToken(''); }}
                className={`w-full text-left surface-card p-4 transition-all ${
                  selectedId === h.id ? 'border-brand-400 bg-lavender-50/70 shadow-soft' : 'hover:bg-lavender-50/40'
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <p className="font-semibold text-sm text-ink-900 truncate">{h.name}</p>
                  <span className="badge-soft text-[10px] py-0.5">{h.myRole}</span>
                </div>
                <p className="mt-1 text-xs text-ink-500">{h.memberCount} member(s)</p>
              </button>
            ))}
          </div>

          {/* Selected Household Detail */}
          <div className="lg:col-span-2 space-y-5">
            {detail && (
              <>
                {/* Members & Roles */}
                <section className="surface-card p-5 space-y-4">
                  <div className="flex flex-wrap items-center justify-between gap-2 border-b border-lavender-100 pb-3">
                    <div>
                      <h2 className="text-base font-bold text-ink-900">{detail.household.name}</h2>
                      {detail.household.description && <p className="text-xs text-ink-500">{detail.household.description}</p>}
                    </div>
                    {!isOwner && (
                      <button type="button" onClick={handleLeave} className="btn-secondary py-1.5 px-3 text-xs text-rose-600 hover:bg-rose-50">
                        <LogOut className="h-3.5 w-3.5" /> Leave
                      </button>
                    )}
                  </div>

                  <ul className="space-y-2">
                    {detail.members.map((m) => (
                      <li key={m.memberId} className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-lavender-100 bg-white px-3.5 py-2.5 text-xs">
                        <div>
                          <p className="font-semibold text-ink-900">{m.fullName} {m.userId === user?.id ? '(you)' : ''}</p>
                          <p className="text-ink-500">{m.email}</p>
                        </div>
                        <div className="flex items-center gap-2">
                          {isOwner && m.role !== 'OWNER' ? (
                            <select value={m.role} onChange={(e) => handleChangeRole(m.userId, e.target.value)} className="input-field py-1 text-[11px] w-28">
                              <option value="ADMIN">ADMIN</option>
                              <option value="MEMBER">MEMBER</option>
                            </select>
                          ) : (
                            <span className="badge-soft text-[10px]">{m.role}</span>
                          )}
                          {isAdminOrOwner && m.role !== 'OWNER' && m.userId !== user?.id && (m.role !== 'ADMIN' || isOwner) && (
                            <button type="button" onClick={() => handleRemoveMember(m)} className="rounded-lg p-1.5 text-ink-400 hover:bg-rose-50 hover:text-rose-600" aria-label="Remove member">
                              <Trash2 className="h-3.5 w-3.5" />
                            </button>
                          )}
                        </div>
                      </li>
                    ))}
                  </ul>

                  {/* Invite form (Owner / Admin) */}
                  {isAdminOrOwner && (
                    <div className="border-t border-lavender-100 pt-4 space-y-3">
                      <p className="text-xs font-semibold text-ink-900 flex items-center gap-1.5">
                        <UserPlus className="h-3.5 w-3.5 text-brand-700" /> Invite family member
                      </p>
                      <form onSubmit={handleInvite} className="flex flex-wrap gap-2">
                        <input type="email" required value={inviteEmail} onChange={(e) => setInviteEmail(e.target.value)} placeholder="member@example.com" className="input-field py-1.5 text-xs flex-1 min-w-[180px]" />
                        <select value={inviteRole} onChange={(e) => setInviteRole(e.target.value)} className="input-field py-1.5 text-xs w-28">
                          <option value="MEMBER">MEMBER</option>
                          {isOwner && <option value="ADMIN">ADMIN</option>}
                        </select>
                        <button type="submit" className="btn-primary py-1.5 px-3 text-xs">Send Invite</button>
                      </form>

                      {lastToken && (
                        <div className="flex items-center justify-between gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-[11px] text-emerald-900">
                          <span className="truncate">One-time invite token: <code className="font-mono">{lastToken}</code></span>
                          <button type="button" onClick={() => { navigator.clipboard?.writeText(lastToken); showNotice('success', 'Copied token.'); }} className="inline-flex items-center gap-1 font-semibold shrink-0">
                            <Copy className="h-3.5 w-3.5" /> Copy
                          </button>
                        </div>
                      )}

                      {detail.invitations?.length > 0 && (
                        <ul className="space-y-1.5">
                          {detail.invitations.map((inv) => (
                            <li key={inv.id} className="flex items-center justify-between gap-2 rounded-lg bg-lavender-50/70 px-3 py-1.5 text-[11px]">
                              <span className="text-ink-700">{inv.invitedEmail} ({inv.role}) — <strong>{inv.status}</strong></span>
                              {inv.status === 'PENDING' && (
                                <button type="button" onClick={() => handleRevokeInvite(inv.id)} className="text-rose-600 font-semibold hover:underline">Revoke</button>
                              )}
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                  )}
                </section>

                {/* Shared Reminders */}
                <section className="surface-card p-5 space-y-3">
                  <h3 className="text-sm font-semibold text-ink-900 flex items-center gap-2">
                    <BellRing className="h-4 w-4 text-brand-700" /> Shared Reminders
                  </h3>
                  {myReminders.length > 0 && (
                    <form onSubmit={handleShareReminder} className="flex flex-wrap gap-2">
                      <select required value={shareReminderId} onChange={(e) => setShareReminderId(e.target.value)} className="input-field py-1.5 text-xs flex-1 min-w-[160px]">
                        <option value="">Choose your reminder to share…</option>
                        {myReminders.map((r) => <option key={r.id} value={r.id}>{r.title}</option>)}
                      </select>
                      <select value={shareAssigneeId} onChange={(e) => setShareAssigneeId(e.target.value)} className="input-field py-1.5 text-xs w-40">
                        <option value="">Assign (optional)</option>
                        {detail.members.map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
                      </select>
                      <button type="submit" className="btn-secondary py-1.5 px-3 text-xs">Share</button>
                    </form>
                  )}
                  {detail.sharedReminders?.length === 0 ? (
                    <p className="text-xs text-ink-500">No reminders shared in this household yet.</p>
                  ) : (
                    <ul className="space-y-2">
                      {detail.sharedReminders.map((sr) => (
                        <li key={sr.id} className="flex items-center justify-between gap-2 rounded-xl border border-lavender-100 bg-white px-3 py-2 text-xs">
                          <div>
                            <p className="font-semibold text-ink-900">{sr.title}</p>
                            <p className="text-ink-500">Shared by {sr.sharedByName}{sr.assignedToName ? ` • Assigned to ${sr.assignedToName}` : ''} • {sr.recurrenceType}</p>
                          </div>
                          {(sr.ownedByCaller || isAdminOrOwner) && (
                            <button type="button" onClick={() => handleUnshareReminder(sr.reminderId)} className="text-rose-600 text-[11px] font-semibold hover:underline">Unshare</button>
                          )}
                        </li>
                      ))}
                    </ul>
                  )}
                </section>

                {/* Audit Trail (Owner/Admin only) */}
                {isAdminOrOwner && detail.recentAudit?.length > 0 && (
                  <section className="surface-card p-5 space-y-3">
                    <h3 className="text-sm font-semibold text-ink-900 flex items-center gap-2">
                      <History className="h-4 w-4 text-brand-700" /> Sharing &amp; Permission Audit Trail
                    </h3>
                    <ul className="space-y-1.5 max-h-56 overflow-y-auto text-[11px]">
                      {detail.recentAudit.map((a) => (
                        <li key={a.id} className="flex items-center justify-between gap-2 rounded-lg bg-lavender-50/50 px-3 py-1.5">
                          <span className="text-ink-700 truncate"><strong>{a.action.replace('HOUSEHOLD_', '')}</strong> — {a.details}</span>
                          <span className="text-ink-400 shrink-0">{new Date(a.createdAt).toLocaleDateString()}</span>
                        </li>
                      ))}
                    </ul>
                  </section>
                )}
              </>
            )}
          </div>
        </div>
      )}

      {/* Create Household Modal */}
      {createOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]" role="dialog" aria-modal="true">
          <div className="surface-card w-full max-w-md p-6 shadow-float">
            <div className="flex items-center justify-between border-b border-lavender-100 pb-3 mb-4">
              <h2 className="text-base font-bold text-ink-900">Create Family Household</h2>
              <button type="button" onClick={() => setCreateOpen(false)} className="p-1 text-ink-500"><X className="h-5 w-5" /></button>
            </div>
            <form onSubmit={handleCreateHousehold} className="space-y-3.5">
              <label className="block space-y-1">
                <span className="text-xs font-medium text-ink-700">Household name *</span>
                <input required value={hhForm.name} onChange={(e) => setHhForm((p) => ({ ...p, name: e.target.value }))} placeholder="e.g., Kumar Family Home" className="input-field" />
              </label>
              <label className="block space-y-1">
                <span className="text-xs font-medium text-ink-700">Description (optional)</span>
                <textarea rows={2} value={hhForm.description} onChange={(e) => setHhForm((p) => ({ ...p, description: e.target.value }))} className="input-field" />
              </label>
              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setCreateOpen(false)} className="btn-secondary">Cancel</button>
                <button type="submit" className="btn-primary">Create</button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
