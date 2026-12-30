import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  Brain,
  Plus,
  Search,
  Pin,
  PinOff,
  Archive,
  ArchiveRestore,
  Pencil,
  Trash2,
  Eye,
  X,
  Lock,
  CheckCircle2,
  AlertCircle,
  RefreshCw,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';

const NOTE_CATEGORIES = [
  { value: 'GENERAL', label: 'General' },
  { value: 'PERSONAL', label: 'Personal' },
  { value: 'ADDRESS', label: 'Address' },
  { value: 'INSTRUCTION', label: 'Instruction' },
  { value: 'ACCOUNT_REF', label: 'Account Reference' },
  { value: 'COMMITMENT', label: 'Commitment' },
  { value: 'PRIVATE', label: 'Private' },
];

const CATEGORY_LABELS = Object.fromEntries(NOTE_CATEGORIES.map((c) => [c.value, c.label]));

const EMPTY_FORM = {
  title: '',
  content: '',
  category: 'GENERAL',
  pinned: false,
  archived: false,
};

function formatDateTime(iso) {
  if (!iso) return '—';
  try {
    return new Intl.DateTimeFormat('en-IN', {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
      hour: 'numeric',
      minute: '2-digit',
    }).format(new Date(iso));
  } catch {
    return iso;
  }
}

export function MemoryPage() {
  const { isAuthenticated } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();

  const [notes, setNotes] = useState([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState('');

  const [searchQuery, setSearchQuery] = useState('');
  const [selectedCategory, setSelectedCategory] = useState('ALL');
  const [showArchived, setShowArchived] = useState(false);

  const [feedback, setFeedback] = useState(null); // { type: 'success' | 'error', text: string }

  // Create / Edit modal state
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingNoteId, setEditingNoteId] = useState(null);
  const [form, setForm] = useState(EMPTY_FORM);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  // View modal state (fetches GET /api/notes/{id})
  const [viewingNote, setViewingNote] = useState(null);
  const [viewingLoading, setViewingLoading] = useState(false);

  // Delete confirmation modal state
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const showNotice = useCallback((type, text) => {
    setFeedback({ type, text });
  }, []);

  useEffect(() => {
    if (!feedback || feedback.type !== 'success') return undefined;
    const timer = setTimeout(() => setFeedback(null), 4000);
    return () => clearTimeout(timer);
  }, [feedback]);

  const fetchNotes = useCallback(async () => {
    if (!isAuthenticated) {
      setNotes([]);
      setLoadError('');
      return;
    }
    setLoading(true);
    setLoadError('');
    try {
      const data = await api.get('/notes');
      setNotes(Array.isArray(data) ? data : []);
    } catch (err) {
      setLoadError(
        err.status === 401
          ? 'Your session has expired. Please sign in again to view your memories.'
          : err.message || 'Could not load your saved notes.'
      );
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated]);

  useEffect(() => {
    fetchNotes();
  }, [fetchNotes]);

  const openCreateModal = useCallback(() => {
    setEditingNoteId(null);
    setForm(EMPTY_FORM);
    setFormError('');
    setEditorOpen(true);
  }, []);

  // Support /memory?action=new quick action from Home dashboard
  useEffect(() => {
    if (isAuthenticated && searchParams.get('action') === 'new') {
      openCreateModal();
      const next = new URLSearchParams(searchParams);
      next.delete('action');
      setSearchParams(next, { replace: true });
    }
  }, [isAuthenticated, searchParams, setSearchParams, openCreateModal]);

  const openEditModal = (note) => {
    setViewingNote(null);
    setEditingNoteId(note.id);
    setForm({
      title: note.title || '',
      content: note.content || '',
      category: note.category || 'GENERAL',
      pinned: Boolean(note.pinned),
      archived: Boolean(note.archived),
    });
    setFormError('');
    setEditorOpen(true);
  };

  const closeEditor = () => {
    if (saving) return;
    setEditorOpen(false);
    setEditingNoteId(null);
    setFormError('');
  };

  const handleSave = async (e) => {
    e.preventDefault();
    const title = form.title.trim();
    const content = form.content.trim();
    if (!title) {
      setFormError('Please enter a title for your note.');
      return;
    }
    if (!content) {
      setFormError('Please enter note content before saving.');
      return;
    }

    setSaving(true);
    setFormError('');
    try {
      const payload = {
        title,
        content,
        category: form.category,
        pinned: form.pinned,
        archived: form.archived,
      };
      if (editingNoteId !== null) {
        const updated = await api.put(`/notes/${editingNoteId}`, payload);
        setNotes((prev) =>
          sortNotes(prev.map((n) => (n.id === editingNoteId ? updated : n)))
        );
        showNotice('success', 'Note updated successfully.');
      } else {
        const created = await api.post('/notes', payload);
        setNotes((prev) => sortNotes([created, ...prev]));
        showNotice('success', 'Note saved to My Memory.');
      }
      setEditorOpen(false);
      setEditingNoteId(null);
      setForm(EMPTY_FORM);
    } catch (err) {
      setFormError(err.message || 'Could not save the note. Please try again.');
    } finally {
      setSaving(false);
    }
  };

  const handleViewNote = async (note) => {
    setViewingNote(note);
    setViewingLoading(true);
    try {
      const fresh = await api.get(`/notes/${note.id}`);
      setViewingNote(fresh);
    } catch (err) {
      setViewingNote(null);
      showNotice('error', err.message || 'Could not load this note.');
    } finally {
      setViewingLoading(false);
    }
  };

  const handleQuickToggle = async (note, field) => {
    const nextValue = !note[field];
    try {
      const updated = await api.put(`/notes/${note.id}`, {
        title: note.title,
        content: note.content,
        category: note.category,
        pinned: field === 'pinned' ? nextValue : note.pinned,
        archived: field === 'archived' ? nextValue : note.archived,
      });
      setNotes((prev) => sortNotes(prev.map((n) => (n.id === note.id ? updated : n))));
      if (viewingNote?.id === note.id) setViewingNote(updated);
      const msg =
        field === 'pinned'
          ? nextValue
            ? 'Note pinned to top.'
            : 'Note unpinned.'
          : nextValue
          ? 'Note moved to Archive.'
          : 'Note restored from Archive.';
      showNotice('success', msg);
    } catch (err) {
      showNotice('error', err.message || 'Could not update the note.');
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await api.delete(`/notes/${deleteTarget.id}`);
      setNotes((prev) => prev.filter((n) => n.id !== deleteTarget.id));
      if (viewingNote?.id === deleteTarget.id) setViewingNote(null);
      setDeleteTarget(null);
      showNotice('success', 'Note deleted from My Memory.');
    } catch (err) {
      showNotice('error', err.message || 'Could not delete the note.');
    } finally {
      setDeleting(false);
    }
  };

  const filteredNotes = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return notes.filter((note) => {
      if (Boolean(note.archived) !== showArchived) return false;
      if (selectedCategory !== 'ALL' && note.category !== selectedCategory) return false;
      if (!q) return true;
      const catLabel = (CATEGORY_LABELS[note.category] || '').toLowerCase();
      return (
        (note.title || '').toLowerCase().includes(q) ||
        (note.content || '').toLowerCase().includes(q) ||
        catLabel.includes(q)
      );
    });
  }, [notes, searchQuery, selectedCategory, showArchived]);

  const activeCount = useMemo(() => notes.filter((n) => !n.archived).length, [notes]);
  const archivedCount = useMemo(() => notes.filter((n) => n.archived).length, [notes]);

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Brain className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">My Memory</h1>
            <p className="mt-1 text-sm text-ink-500">
              Personal notes, instructions, addresses, and things you never want to forget.
            </p>
          </div>
        </div>

        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 mb-3">
            <Lock className="h-5 w-5" />
          </div>
          <h2 className="text-base font-semibold text-ink-900">Sign in to access your memories</h2>
          <p className="mt-1.5 max-w-sm text-sm text-ink-500">
            Your notes are strictly private and encrypted to your authenticated LIFELOOP account.
          </p>
          <div className="mt-5 flex flex-wrap items-center justify-center gap-3">
            <Link to="/login" className="btn-primary">
              Sign in
            </Link>
            <Link to="/register" className="btn-secondary">
              Create free account
            </Link>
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
            <Brain className="h-6 w-6" />
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2.5">
              <h1 className="text-2xl font-bold tracking-tight text-ink-900">My Memory</h1>
              <span className="badge-soft">{activeCount} active</span>
            </div>
            <p className="mt-1 text-sm text-ink-500">
              Save personal notes, instructions, addresses, and reminders — strictly private to you.
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2 self-start sm:self-auto">
          <button
            type="button"
            onClick={fetchNotes}
            disabled={loading}
            className="btn-secondary py-2.5 px-3"
            aria-label="Refresh notes"
            title="Refresh notes"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          <button type="button" onClick={openCreateModal} className="btn-primary">
            <Plus className="h-4 w-4" />
            Add Note
          </button>
        </div>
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
            aria-label="Dismiss message"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* Search, View Toggle & Category Filter */}
      <div className="surface-card p-4 space-y-3.5">
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
          <div className="relative flex-1">
            <Search className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-400" />
            <input
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search notes by title, content, or category…"
              className="input-field pl-10 py-2"
              aria-label="Search notes"
            />
          </div>

          <div className="inline-flex rounded-xl border border-lavender-200 bg-lavender-50 p-1 self-start sm:self-auto">
            <button
              type="button"
              onClick={() => setShowArchived(false)}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors ${
                !showArchived
                  ? 'bg-white text-brand-800 shadow-soft'
                  : 'text-ink-500 hover:text-ink-800'
              }`}
            >
              Active ({activeCount})
            </button>
            <button
              type="button"
              onClick={() => setShowArchived(true)}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors ${
                showArchived
                  ? 'bg-white text-brand-800 shadow-soft'
                  : 'text-ink-500 hover:text-ink-800'
              }`}
            >
              Archived ({archivedCount})
            </button>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          <button
            type="button"
            onClick={() => setSelectedCategory('ALL')}
            className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
              selectedCategory === 'ALL'
                ? 'bg-brand-700 text-white'
                : 'bg-lavender-100 text-ink-600 hover:bg-lavender-200/70'
            }`}
          >
            All
          </button>
          {NOTE_CATEGORIES.map((cat) => (
            <button
              key={cat.value}
              type="button"
              onClick={() => setSelectedCategory(cat.value)}
              className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
                selectedCategory === cat.value
                  ? 'bg-brand-700 text-white'
                  : 'bg-lavender-100 text-ink-600 hover:bg-lavender-200/70'
              }`}
            >
              {cat.label}
            </button>
          ))}
        </div>
      </div>

      {/* Content Area */}
      {loading ? (
        <div className="surface-card">
          <LifeLoopLoader label="Loading your memories…" />
        </div>
      ) : loadError ? (
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center" role="alert">
          <AlertCircle className="h-6 w-6 text-rose-600 mb-2" />
          <p className="text-sm font-semibold text-ink-900">Could not load notes</p>
          <p className="mt-1 max-w-sm text-xs text-ink-500">{loadError}</p>
          <button type="button" onClick={fetchNotes} className="btn-secondary mt-4 text-xs py-2">
            Try again
          </button>
        </div>
      ) : filteredNotes.length === 0 ? (
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <Brain className="h-7 w-7 text-ink-400 mb-2.5" />
          <h2 className="text-base font-semibold text-ink-900">
            {notes.length === 0
              ? 'No memories saved yet'
              : showArchived
              ? 'No archived notes'
              : 'No matching notes found'}
          </h2>
          <p className="mt-1 max-w-sm text-sm text-ink-500">
            {notes.length === 0
              ? 'Add your first note — or say "Hey LIFELOOP, remember this…" to save one hands-free.'
              : searchQuery || selectedCategory !== 'ALL'
              ? 'Try clearing your search text or selecting a different category.'
              : 'Notes you archive will appear here.'}
          </p>
          {!showArchived && notes.length === 0 && (
            <button type="button" onClick={openCreateModal} className="btn-primary mt-4 text-xs py-2">
              <Plus className="h-4 w-4" />
              Add your first note
            </button>
          )}
          {(searchQuery || selectedCategory !== 'ALL') && (
            <button
              type="button"
              onClick={() => {
                setSearchQuery('');
                setSelectedCategory('ALL');
              }}
              className="btn-secondary mt-4 text-xs py-2"
            >
              Clear filters
            </button>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">
          {filteredNotes.map((note) => (
            <article
              key={note.id}
              className={`surface-card flex flex-col p-5 transition-all duration-150 hover:border-brand-300 hover:shadow-card ${
                note.pinned ? 'border-brand-300/90 bg-gradient-to-b from-lavender-50/60 to-white' : ''
              }`}
            >
              <div className="flex items-start justify-between gap-2">
                <div className="flex flex-wrap items-center gap-1.5">
                  <span className="badge-soft text-[11px] py-0.5">
                    {CATEGORY_LABELS[note.category] || note.category}
                  </span>
                  {note.pinned && (
                    <span className="inline-flex items-center gap-1 rounded-full bg-brand-700 px-2 py-0.5 text-[10px] font-semibold text-white">
                      <Pin className="h-2.5 w-2.5" />
                      Pinned
                    </span>
                  )}
                </div>

                <button
                  type="button"
                  onClick={() => handleQuickToggle(note, 'pinned')}
                  className={`rounded-lg p-1.5 transition-colors ${
                    note.pinned
                      ? 'text-brand-700 hover:bg-lavender-100'
                      : 'text-ink-400 hover:bg-lavender-100 hover:text-brand-700'
                  }`}
                  aria-label={note.pinned ? 'Unpin note' : 'Pin note'}
                  title={note.pinned ? 'Unpin' : 'Pin'}
                >
                  {note.pinned ? <PinOff className="h-4 w-4" /> : <Pin className="h-4 w-4" />}
                </button>
              </div>

              <button
                type="button"
                onClick={() => handleViewNote(note)}
                className="mt-3 text-left flex-1 group"
              >
                <h3 className="text-base font-semibold text-ink-900 line-clamp-1 group-hover:text-brand-800 transition-colors">
                  {note.title}
                </h3>
                <p className="mt-1.5 text-sm text-ink-600 line-clamp-3 whitespace-pre-wrap break-words">
                  {note.content}
                </p>
              </button>

              <div className="mt-4 flex items-center justify-between gap-2 border-t border-lavender-100 pt-3">
                <span className="text-[11px] text-ink-400 truncate">
                  {formatDateTime(note.updatedAt || note.createdAt)}
                </span>

                <div className="flex items-center gap-0.5 shrink-0">
                  <button
                    type="button"
                    onClick={() => handleViewNote(note)}
                    className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                    aria-label="View note"
                    title="View"
                  >
                    <Eye className="h-4 w-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => openEditModal(note)}
                    className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                    aria-label="Edit note"
                    title="Edit"
                  >
                    <Pencil className="h-4 w-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => handleQuickToggle(note, 'archived')}
                    className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                    aria-label={note.archived ? 'Restore note' : 'Archive note'}
                    title={note.archived ? 'Restore' : 'Archive'}
                  >
                    {note.archived ? (
                      <ArchiveRestore className="h-4 w-4" />
                    ) : (
                      <Archive className="h-4 w-4" />
                    )}
                  </button>
                  <button
                    type="button"
                    onClick={() => setDeleteTarget(note)}
                    className="rounded-lg p-1.5 text-ink-500 hover:bg-rose-50 hover:text-rose-600"
                    aria-label="Delete note"
                    title="Delete"
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              </div>
            </article>
          ))}
        </div>
      )}

      {/* Create / Edit Modal */}
      {editorOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/35 p-4 backdrop-blur-[2px]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="note-editor-title"
        >
          <div className="surface-card w-full max-w-lg max-h-[90vh] overflow-y-auto p-6 shadow-float animate-fade-in">
            <div className="flex items-center justify-between border-b border-lavender-100 pb-3.5">
              <h2 id="note-editor-title" className="text-lg font-bold text-ink-900">
                {editingNoteId !== null ? 'Edit note' : 'Add new note'}
              </h2>
              <button
                type="button"
                onClick={closeEditor}
                className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100"
                aria-label="Close modal"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            {formError && (
              <div
                className="mt-4 flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700"
                role="alert"
              >
                <AlertCircle className="h-4 w-4 shrink-0 mt-0.5" />
                <span>{formError}</span>
              </div>
            )}

            <form onSubmit={handleSave} className="mt-4 space-y-4">
              <div>
                <label htmlFor="note-title" className="block text-sm font-medium text-ink-700 mb-1.5">
                  Title
                </label>
                <input
                  id="note-title"
                  type="text"
                  required
                  maxLength={200}
                  value={form.title}
                  onChange={(e) => setForm((prev) => ({ ...prev, title: e.target.value }))}
                  placeholder="e.g., Spare house key location"
                  className="input-field"
                />
              </div>

              <div>
                <label htmlFor="note-category" className="block text-sm font-medium text-ink-700 mb-1.5">
                  Category
                </label>
                <select
                  id="note-category"
                  value={form.category}
                  onChange={(e) => setForm((prev) => ({ ...prev, category: e.target.value }))}
                  className="input-field"
                >
                  {NOTE_CATEGORIES.map((cat) => (
                    <option key={cat.value} value={cat.value}>
                      {cat.label}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label htmlFor="note-content" className="block text-sm font-medium text-ink-700 mb-1.5">
                  Note details
                </label>
                <textarea
                  id="note-content"
                  rows={5}
                  required
                  maxLength={20000}
                  value={form.content}
                  onChange={(e) => setForm((prev) => ({ ...prev, content: e.target.value }))}
                  placeholder="Write what you want LIFELOOP to remember…"
                  className="input-field resize-y"
                />
                <p className="mt-1 text-[11px] text-ink-400">
                  Do not store account passwords here — use the Password Vault (coming next in Phase 3).
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-5 pt-1">
                <label className="inline-flex items-center gap-2 text-sm text-ink-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={form.pinned}
                    onChange={(e) => setForm((prev) => ({ ...prev, pinned: e.target.checked }))}
                    className="h-4 w-4 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
                  />
                  Pin to top
                </label>
                <label className="inline-flex items-center gap-2 text-sm text-ink-700 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={form.archived}
                    onChange={(e) => setForm((prev) => ({ ...prev, archived: e.target.checked }))}
                    className="h-4 w-4 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
                  />
                  Archived
                </label>
              </div>

              <div className="flex items-center justify-end gap-2.5 border-t border-lavender-100 pt-4">
                <button type="button" onClick={closeEditor} disabled={saving} className="btn-secondary">
                  Cancel
                </button>
                <button type="submit" disabled={saving} className="btn-primary">
                  {saving ? 'Saving…' : editingNoteId !== null ? 'Save changes' : 'Save note'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* View Modal */}
      {viewingNote && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/35 p-4 backdrop-blur-[2px]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="note-view-title"
        >
          <div className="surface-card w-full max-w-lg max-h-[90vh] overflow-y-auto p-6 shadow-float animate-fade-in">
            <div className="flex items-start justify-between gap-3 border-b border-lavender-100 pb-3.5">
              <div className="space-y-1.5 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="badge-soft text-[11px] py-0.5">
                    {CATEGORY_LABELS[viewingNote.category] || viewingNote.category}
                  </span>
                  {viewingNote.pinned && (
                    <span className="inline-flex items-center gap-1 rounded-full bg-brand-700 px-2 py-0.5 text-[10px] font-semibold text-white">
                      <Pin className="h-2.5 w-2.5" />
                      Pinned
                    </span>
                  )}
                  {viewingNote.archived && (
                    <span className="rounded-full bg-ink-100 px-2 py-0.5 text-[10px] font-semibold text-ink-600">
                      Archived
                    </span>
                  )}
                </div>
                <h2 id="note-view-title" className="text-xl font-bold text-ink-900 break-words">
                  {viewingNote.title}
                </h2>
              </div>
              <button
                type="button"
                onClick={() => setViewingNote(null)}
                className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 shrink-0"
                aria-label="Close note"
              >
                <X className="h-5 w-5" />
              </button>
            </div>

            <div className="py-5">
              {viewingLoading ? (
                <p className="text-xs text-ink-400">Refreshing latest version…</p>
              ) : null}
              <p className="text-sm leading-relaxed text-ink-800 whitespace-pre-wrap break-words">
                {viewingNote.content}
              </p>
            </div>

            <div className="space-y-1 border-t border-lavender-100 pt-3.5 text-xs text-ink-500">
              <p>Created: {formatDateTime(viewingNote.createdAt)}</p>
              <p>Last updated: {formatDateTime(viewingNote.updatedAt)}</p>
            </div>

            <div className="mt-5 flex flex-wrap items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setDeleteTarget(viewingNote)}
                className="inline-flex items-center gap-1.5 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2 text-xs font-semibold text-rose-700 hover:bg-rose-100"
              >
                <Trash2 className="h-3.5 w-3.5" />
                Delete
              </button>
              <button
                type="button"
                onClick={() => openEditModal(viewingNote)}
                className="btn-primary py-2 px-4 text-xs"
              >
                <Pencil className="h-3.5 w-3.5" />
                Edit note
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Delete Confirmation Modal */}
      {deleteTarget && (
        <div
          className="fixed inset-0 z-[60] flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]"
          role="alertdialog"
          aria-modal="true"
          aria-labelledby="note-delete-title"
        >
          <div className="surface-card w-full max-w-sm p-6 shadow-float animate-fade-in">
            <h2 id="note-delete-title" className="text-base font-bold text-ink-900">
              Delete this note?
            </h2>
            <p className="mt-2 text-sm text-ink-600">
              &ldquo;{deleteTarget.title}&rdquo; will be removed from My Memory.
            </p>
            <div className="mt-5 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setDeleteTarget(null)}
                disabled={deleting}
                className="btn-secondary py-2 text-xs"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmDelete}
                disabled={deleting}
                className="inline-flex items-center justify-center gap-1.5 rounded-xl bg-rose-600 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-700 disabled:opacity-50"
              >
                {deleting ? 'Deleting…' : 'Delete note'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function sortNotes(list) {
  return [...list].sort((a, b) => {
    if (Boolean(a.pinned) !== Boolean(b.pinned)) {
      return a.pinned ? -1 : 1;
    }
    const ta = a.updatedAt ? new Date(a.updatedAt).getTime() : 0;
    const tb = b.updatedAt ? new Date(b.updatedAt).getTime() : 0;
    return tb - ta;
  });
}
