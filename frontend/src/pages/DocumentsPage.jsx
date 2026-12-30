import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  FileText,
  Upload,
  Search,
  Eye,
  Download,
  Pencil,
  Trash2,
  X,
  Lock,
  RefreshCw,
  CheckCircle2,
  AlertCircle,
  CalendarClock,
  FileImage,
  ShieldCheck,
  ScanText,
  LayoutGrid,
  List,
  Sparkles,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';

const DOCUMENT_CATEGORIES = [
  { value: 'IDENTITY_DOCUMENTS', label: 'Identity Documents' },
  { value: 'EDUCATION_CERTIFICATES', label: 'Education Certificates' },
  { value: 'MEDICAL_DOCUMENTS', label: 'Medical Documents' },
  { value: 'INSURANCE', label: 'Insurance' },
  { value: 'BILLS_AND_RECEIPTS', label: 'Bills and Receipts' },
  { value: 'BANK_DOCUMENTS', label: 'Bank Documents' },
  { value: 'PROPERTY_DOCUMENTS', label: 'Property Documents' },
  { value: 'RENTAL_AGREEMENTS', label: 'Rental Agreements' },
  { value: 'VEHICLE_DOCUMENTS', label: 'Vehicle Documents' },
  { value: 'WARRANTIES', label: 'Warranties' },
  { value: 'PERSONAL_DOCUMENTS', label: 'Personal Documents' },
  { value: 'OTHER', label: 'Other' },
];

const MAX_BYTES = 10 * 1024 * 1024;
const ALLOWED_TYPES = ['application/pdf', 'image/jpeg', 'image/png'];
const ALLOWED_EXT_RE = /\.(pdf|jpg|jpeg|png)$/i;

function formatBytes(bytes) {
  if (!bytes || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function formatDate(iso) {
  if (!iso) return '—';
  try {
    const val = iso.length === 10 ? `${iso}T00:00:00` : iso;
    return new Intl.DateTimeFormat('en-IN', {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
    }).format(new Date(val));
  } catch {
    return iso;
  }
}

function isExpiringSoon(expiryDate) {
  if (!expiryDate) return false;
  const exp = new Date(`${expiryDate}T00:00:00`).getTime();
  const now = new Date();
  now.setHours(0, 0, 0, 0);
  const diffDays = (exp - now.getTime()) / (1000 * 60 * 60 * 24);
  return diffDays >= 0 && diffDays <= 30;
}

function ocrBadge(status) {
  switch (status) {
    case 'COMPLETED':
      return { label: 'OCR ready', cls: 'bg-emerald-50 text-emerald-700 border-emerald-200' };
    case 'NO_TEXT_FOUND':
      return { label: 'No text detected', cls: 'bg-lavender-100 text-ink-600 border-lavender-200' };
    case 'UNAVAILABLE':
      return { label: 'OCR unavailable', cls: 'bg-lavender-100 text-ink-500 border-lavender-200' };
    case 'DISABLED':
      return { label: 'OCR disabled', cls: 'bg-lavender-100 text-ink-500 border-lavender-200' };
    case 'FAILED':
      return { label: 'OCR failed', cls: 'bg-amber-50 text-amber-700 border-amber-200' };
    default:
      return { label: 'OCR pending', cls: 'bg-lavender-100 text-ink-500 border-lavender-200' };
  }
}

export function DocumentsPage() {
  const { isAuthenticated } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();

  const [documents, setDocuments] = useState([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [feedback, setFeedback] = useState(null);

  const [searchQuery, setSearchQuery] = useState('');
  const [selectedCategory, setSelectedCategory] = useState('');
  const [showArchived, setShowArchived] = useState(false);
  const [expiringOnly, setExpiringOnly] = useState(false);
  const [viewMode, setViewMode] = useState('grid'); // grid | list

  // Upload modal
  const [uploadOpen, setUploadOpen] = useState(false);
  const [dragActive, setDragActive] = useState(false);
  const [selectedFile, setSelectedFile] = useState(null);
  const [uploadForm, setUploadForm] = useState({
    displayName: '',
    category: 'BILLS_AND_RECEIPTS',
    expiryDate: '',
    description: '',
  });
  const [uploadError, setUploadError] = useState('');
  const [uploading, setUploading] = useState(false);
  const fileInputRef = useRef(null);

  // Edit modal
  const [editTarget, setEditTarget] = useState(null);
  const [editForm, setEditForm] = useState({
    displayName: '',
    category: 'OTHER',
    expiryDate: '',
    description: '',
    archived: false,
  });
  const [editError, setEditError] = useState('');
  const [savingEdit, setSavingEdit] = useState(false);

  // Preview + OCR modal
  const [previewDoc, setPreviewDoc] = useState(null);
  const [previewUrl, setPreviewUrl] = useState('');
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState('');
  const [ocrData, setOcrData] = useState(null);
  const [ocrLoading, setOcrLoading] = useState(false);
  const [ocrRunning, setOcrRunning] = useState(false);
  const [ocrStatusInfo, setOcrStatusInfo] = useState(null);
  const [previewTab, setPreviewTab] = useState('file'); // file | ocr

  // Explicit opt-in Document AI Ask state
  const [askQuestion, setAskQuestion] = useState('');
  const [askAuthorized, setAskAuthorized] = useState(false);
  const [askBusy, setAskBusy] = useState(false);
  const [askResult, setAskResult] = useState(null);
  const [askError, setAskError] = useState('');

  // Delete confirmation modal
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const showNotice = useCallback((type, text) => setFeedback({ type, text }), []);

  useEffect(() => {
    if (!feedback || feedback.type !== 'success') return undefined;
    const t = setTimeout(() => setFeedback(null), 4000);
    return () => clearTimeout(t);
  }, [feedback]);

  const fetchDocuments = useCallback(async () => {
    if (!isAuthenticated) return;
    setLoading(true);
    setLoadError('');
    try {
      const params = new URLSearchParams();
      params.set('archived', String(showArchived));
      if (selectedCategory) params.set('category', selectedCategory);
      if (expiringOnly) params.set('expiringSoon', 'true');
      if (searchQuery.trim()) params.set('q', searchQuery.trim());
      const data = await api.get(`/documents?${params.toString()}`);
      setDocuments(Array.isArray(data) ? data : []);
    } catch (err) {
      setLoadError(err.message || 'Could not load your documents.');
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated, showArchived, selectedCategory, expiringOnly, searchQuery]);

  const fetchOcrStatus = useCallback(async () => {
    if (!isAuthenticated) return;
    try {
      const status = await api.get('/documents/ocr/status');
      setOcrStatusInfo(status);
    } catch {
      // Ignore silently if status probe fails
    }
  }, [isAuthenticated]);

  useEffect(() => {
    fetchDocuments();
  }, [fetchDocuments]);

  useEffect(() => {
    fetchOcrStatus();
  }, [fetchOcrStatus]);

  // Support /documents?action=upload&category=...&name=... from Home & AI Assistant
  useEffect(() => {
    if (isAuthenticated && searchParams.get('action') === 'upload') {
      const reqCategory = searchParams.get('category');
      const reqName = searchParams.get('name');
      const validCat = DOCUMENT_CATEGORIES.some((c) => c.value === reqCategory) ? reqCategory : null;
      setUploadForm((prev) => ({
        ...prev,
        ...(validCat ? { category: validCat } : {}),
        ...(reqName ? { displayName: reqName } : {}),
      }));
      setUploadOpen(true);
      const next = new URLSearchParams(searchParams);
      next.delete('action');
      next.delete('category');
      next.delete('name');
      setSearchParams(next, { replace: true });
    }
  }, [isAuthenticated, searchParams, setSearchParams]);

  // Clean up object URL on unmount / close
  const closePreview = useCallback(() => {
    setPreviewDoc(null);
    setPreviewError('');
    setOcrData(null);
    setAskQuestion('');
    setAskAuthorized(false);
    setAskResult(null);
    setAskError('');
    setPreviewTab('file');
    setPreviewUrl((old) => {
      if (old) URL.revokeObjectURL(old);
      return '';
    });
  }, []);

  useEffect(() => {
    return () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl);
    };
  }, [previewUrl]);

  const validateAndPickFile = (file) => {
    setUploadError('');
    if (!file) return;
    if (!ALLOWED_EXT_RE.test(file.name) || (file.type && !ALLOWED_TYPES.includes(file.type))) {
      setUploadError('Only PDF, JPG, JPEG, and PNG files are allowed.');
      return;
    }
    if (file.size > MAX_BYTES) {
      setUploadError('File exceeds the 10 MB maximum upload size.');
      return;
    }
    setSelectedFile(file);
    setUploadForm((prev) => ({
      ...prev,
      displayName: prev.displayName || file.name.replace(/\.[^.]+$/, ''),
    }));
  };

  const handleDrop = (e) => {
    e.preventDefault();
    setDragActive(false);
    const file = e.dataTransfer?.files?.[0];
    validateAndPickFile(file);
  };

  const handleUploadSubmit = async (e) => {
    e.preventDefault();
    if (!selectedFile) {
      setUploadError('Please select or drop a file to upload.');
      return;
    }
    setUploading(true);
    setUploadError('');
    try {
      const fd = new FormData();
      fd.append('file', selectedFile);
      fd.append('category', uploadForm.category);
      if (uploadForm.displayName.trim()) fd.append('displayName', uploadForm.displayName.trim());
      if (uploadForm.expiryDate) fd.append('expiryDate', uploadForm.expiryDate);
      if (uploadForm.description.trim()) fd.append('description', uploadForm.description.trim());

      await api.post('/documents', fd);
      setUploadOpen(false);
      setSelectedFile(null);
      setUploadForm({ displayName: '', category: 'BILLS_AND_RECEIPTS', expiryDate: '', description: '' });
      await fetchDocuments();
      showNotice('success', 'Document encrypted with AES-256-GCM and uploaded securely.');
    } catch (err) {
      setUploadError(err.message || 'Upload failed.');
    } finally {
      setUploading(false);
    }
  };

  const openPreview = async (doc) => {
    setPreviewDoc(doc);
    setPreviewTab('file');
    setPreviewError('');
    setOcrData(null);
    setPreviewLoading(true);
    setPreviewUrl((old) => {
      if (old) URL.revokeObjectURL(old);
      return '';
    });
    try {
      const res = await fetch(`/api/documents/${doc.id}/preview`, { credentials: 'include' });
      if (!res.ok) throw new Error(`Could not load document preview (${res.status}).`);
      const blob = await res.blob();
      setPreviewUrl(URL.createObjectURL(blob));
    } catch (err) {
      setPreviewError(err.message || 'Preview unavailable.');
    } finally {
      setPreviewLoading(false);
    }
  };

  const loadOcrForPreview = async (doc) => {
    setPreviewTab('ocr');
    if (ocrData || ocrLoading) return;
    setOcrLoading(true);
    try {
      const res = await api.get(`/documents/${doc.id}/ocr`);
      setOcrData(res);
    } catch (err) {
      setOcrData({ ocrStatus: 'FAILED', extractedText: null, error: err.message });
    } finally {
      setOcrLoading(false);
    }
  };

  const handleRerunOcr = async (doc) => {
    if (!doc || ocrRunning) return;
    setOcrRunning(true);
    setAskError('');
    try {
      const res = await api.post(`/documents/${doc.id}/ocr/extract`, {});
      setOcrData(res);
      setPreviewDoc((prev) => (prev && prev.id === doc.id ? { ...prev, ocrStatus: res.ocrStatus, hasOcrText: Boolean(res.extractedText) } : prev));
      await fetchDocuments();
      showNotice(res.ocrStatus === 'COMPLETED' ? 'success' : 'error',
        res.ocrStatus === 'COMPLETED'
          ? 'OCR extraction completed and stored encrypted.'
          : `OCR finished with status: ${res.ocrStatus}.`);
    } catch (err) {
      showNotice('error', err.message || 'Could not re-run OCR extraction.');
    } finally {
      setOcrRunning(false);
    }
  };

  const handleApplySuggestedExpiry = async (doc, suggestedDate) => {
    if (!doc || !suggestedDate) return;
    try {
      const updated = await api.put(`/documents/${doc.id}`, {
        displayName: doc.displayName,
        category: doc.category,
        expiryDate: suggestedDate,
        description: doc.description || null,
        archived: Boolean(doc.archived),
      });
      setPreviewDoc(updated);
      await fetchDocuments();
      showNotice('success', `Saved expiry date ${suggestedDate} to "${doc.displayName}".`);
    } catch (err) {
      showNotice('error', err.message || 'Could not apply expiry date.');
    }
  };

  const handleAskDocument = async (e) => {
    e.preventDefault();
    if (!previewDoc || !askQuestion.trim() || !askAuthorized || askBusy) return;
    setAskBusy(true);
    setAskError('');
    setAskResult(null);
    try {
      const res = await api.post(`/documents/${previewDoc.id}/ask`, {
        question: askQuestion.trim(),
        authorizedToShareOcr: true,
      });
      setAskResult(res);
    } catch (err) {
      setAskError(err.message || 'Could not query this document.');
    } finally {
      setAskBusy(false);
    }
  };

  const handleDownload = async (doc) => {
    try {
      const res = await fetch(`/api/documents/${doc.id}/download`, { credentials: 'include' });
      if (!res.ok) throw new Error('Download failed.');
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = doc.originalFilename || `${doc.displayName}.${doc.fileExtension}`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (err) {
      showNotice('error', err.message || 'Could not download document.');
    }
  };

  const openEdit = (doc) => {
    setEditTarget(doc);
    setEditForm({
      displayName: doc.displayName || '',
      category: doc.category || 'OTHER',
      expiryDate: doc.expiryDate || '',
      description: doc.description || '',
      archived: Boolean(doc.archived),
    });
    setEditError('');
  };

  const handleSaveEdit = async (e) => {
    e.preventDefault();
    if (!editTarget) return;
    setSavingEdit(true);
    setEditError('');
    try {
      await api.put(`/documents/${editTarget.id}`, {
        displayName: editForm.displayName.trim(),
        category: editForm.category,
        expiryDate: editForm.expiryDate || null,
        description: editForm.description.trim() || null,
        archived: editForm.archived,
      });
      setEditTarget(null);
      await fetchDocuments();
      showNotice('success', 'Document metadata updated.');
    } catch (err) {
      setEditError(err.message || 'Could not update document.');
    } finally {
      setSavingEdit(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await api.delete(`/documents/${deleteTarget.id}`);
      if (previewDoc?.id === deleteTarget.id) closePreview();
      setDeleteTarget(null);
      await fetchDocuments();
      showNotice('success', 'Document permanently deleted from encrypted storage.');
    } catch (err) {
      showNotice('error', err.message || 'Could not delete document.');
    } finally {
      setDeleting(false);
    }
  };

  const expiringCount = useMemo(
    () => documents.filter((d) => d.expired || isExpiringSoon(d.expiryDate)).length,
    [documents]
  );

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <FileText className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Secure Documents</h1>
            <p className="mt-1 text-sm text-ink-500">
              Private AES-256-GCM encrypted storage for bills, IDs, certificates, warranties, and insurance.
            </p>
          </div>
        </div>
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <Lock className="h-8 w-8 text-brand-700 mb-3" />
          <h2 className="text-base font-semibold text-ink-900">Sign in to access your documents</h2>
          <p className="mt-1.5 max-w-sm text-sm text-ink-500">
            Uploaded files are encrypted outside public folders and strictly scoped to your account.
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
            <FileText className="h-6 w-6" />
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2.5">
              <h1 className="text-2xl font-bold tracking-tight text-ink-900">Secure Documents</h1>
              <span className="badge-soft">
                <ShieldCheck className="h-3 w-3" />
                AES-256-GCM
              </span>
              {expiringCount > 0 && (
                <span className="inline-flex items-center gap-1 rounded-full bg-amber-50 border border-amber-200 px-2.5 py-0.5 text-xs font-semibold text-amber-800">
                  <CalendarClock className="h-3 w-3" />
                  {expiringCount} expiring/expired
                </span>
              )}
            </div>
            <p className="mt-1 text-sm text-ink-500">
              PDF, JPG, JPEG &amp; PNG up to 10 MB — encrypted outside public folders.
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2 self-start sm:self-auto">
          <button
            type="button"
            onClick={fetchDocuments}
            disabled={loading}
            className="btn-secondary py-2 px-2.5"
            aria-label="Refresh documents"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          <button type="button" onClick={() => setUploadOpen(true)} className="btn-primary py-2 px-4 text-xs sm:text-sm">
            <Upload className="h-4 w-4" />
            Upload Document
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
          <button type="button" onClick={() => setFeedback(null)} className="rounded-lg p-1 hover:bg-black/5">
            <X className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* OCR Dependency Status Banner (shown only when local OCR tools are missing/disabled) */}
      {ocrStatusInfo && (!ocrStatusInfo.ocrEnabled || !ocrStatusInfo.tesseractAvailable || !ocrStatusInfo.pdftotextAvailable || !ocrStatusInfo.pdftoppmAvailable) && (
        <div className="rounded-xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs text-amber-900">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2 font-semibold">
              <ScanText className="h-4 w-4 text-amber-700 shrink-0" />
              <span>
                Local OCR status: Tesseract {ocrStatusInfo.tesseractAvailable ? 'ready' : 'missing'} • Poppler PDF{' '}
                {ocrStatusInfo.pdftotextAvailable && ocrStatusInfo.pdftoppmAvailable ? 'ready' : 'missing'}
              </span>
            </div>
            <button
              type="button"
              onClick={fetchOcrStatus}
              className="text-[11px] font-semibold text-amber-800 underline hover:text-amber-950"
            >
              Re-check
            </button>
          </div>
          {ocrStatusInfo.installInstructions && (
            <p className="mt-1 text-[11px] text-amber-800/90 leading-relaxed">{ocrStatusInfo.installInstructions}</p>
          )}
        </div>
      )}

      {/* Search & Filters */}
      <div className="surface-card p-4 space-y-3">
        <div className="flex flex-col gap-3 md:flex-row md:items-center">
          <div className="relative flex-1">
            <Search className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-400" />
            <input
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search documents by name, category, or description…"
              className="input-field pl-10 py-2"
            />
          </div>

          <select
            value={selectedCategory}
            onChange={(e) => setSelectedCategory(e.target.value)}
            className="input-field md:w-56 py-2"
          >
            <option value="">All categories</option>
            {DOCUMENT_CATEGORIES.map((c) => (
              <option key={c.value} value={c.value}>{c.label}</option>
            ))}
          </select>

          <div className="inline-flex rounded-xl border border-lavender-200 bg-lavender-50 p-1 self-start md:self-auto">
            <button
              type="button"
              onClick={() => setViewMode('grid')}
              aria-label="Grid view"
              className={`rounded-lg p-1.5 ${viewMode === 'grid' ? 'bg-white text-brand-800 shadow-soft' : 'text-ink-500'}`}
            >
              <LayoutGrid className="h-4 w-4" />
            </button>
            <button
              type="button"
              onClick={() => setViewMode('list')}
              aria-label="List view"
              className={`rounded-lg p-1.5 ${viewMode === 'list' ? 'bg-white text-brand-800 shadow-soft' : 'text-ink-500'}`}
            >
              <List className="h-4 w-4" />
            </button>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-3 text-xs">
          <button
            type="button"
            onClick={() => setShowArchived(false)}
            className={`rounded-full px-3 py-1 font-medium ${!showArchived ? 'bg-brand-700 text-white' : 'bg-lavender-100 text-ink-600'}`}
          >
            Active
          </button>
          <button
            type="button"
            onClick={() => setShowArchived(true)}
            className={`rounded-full px-3 py-1 font-medium ${showArchived ? 'bg-brand-700 text-white' : 'bg-lavender-100 text-ink-600'}`}
          >
            Archived
          </button>
          <label className="inline-flex items-center gap-1.5 text-ink-600 cursor-pointer ml-1">
            <input
              type="checkbox"
              checked={expiringOnly}
              onChange={(e) => setExpiringOnly(e.target.checked)}
              className="rounded border-lavender-300 text-brand-700"
            />
            Expiring within 30 days / Expired
          </label>
        </div>
      </div>

      {/* Document Display */}
      {loading ? (
        <div className="surface-card">
          <LifeLoopLoader label="Loading your secure documents…" />
        </div>
      ) : loadError ? (
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center" role="alert">
          <AlertCircle className="h-6 w-6 text-rose-600 mb-2" />
          <p className="text-sm font-semibold text-ink-900">Could not load documents</p>
          <p className="mt-1 text-xs text-ink-500">{loadError}</p>
          <button type="button" onClick={fetchDocuments} className="btn-secondary mt-4 text-xs py-2">Try again</button>
        </div>
      ) : documents.length === 0 ? (
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <FileText className="h-7 w-7 text-ink-400 mb-2" />
          <p className="text-base font-semibold text-ink-900">No documents found</p>
          <p className="mt-1 max-w-sm text-sm text-ink-500">
            Upload bills, insurance policies, certificates, or warranties — encrypted automatically on upload.
          </p>
          <button type="button" onClick={() => setUploadOpen(true)} className="btn-primary mt-4 text-xs py-2">
            <Upload className="h-4 w-4" />
            Upload your first document
          </button>
        </div>
      ) : viewMode === 'grid' ? (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">
          {documents.map((doc) => {
            const ocr = ocrBadge(doc.ocrStatus);
            const soon = isExpiringSoon(doc.expiryDate);
            return (
              <article key={doc.id} className="surface-card flex flex-col p-5 gap-3 hover:border-brand-300 hover:shadow-card transition-all">
                <div className="flex items-start justify-between gap-2">
                  <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-lavender-100 text-brand-700">
                    {doc.fileExtension === 'pdf' ? <FileText className="h-5 w-5" /> : <FileImage className="h-5 w-5" />}
                  </div>
                  <span className="badge-soft text-[10px] py-0.5 text-center">{doc.categoryLabel}</span>
                </div>

                <div className="min-w-0 flex-1">
                  <h3 className="text-sm font-semibold text-ink-900 truncate">{doc.displayName}</h3>
                  <p className="mt-0.5 text-[11px] text-ink-400 truncate">
                    {doc.fileExtension.toUpperCase()} • {formatBytes(doc.fileSizeBytes)} • {formatDate(doc.createdAt)}
                  </p>
                  {doc.description && (
                    <p className="mt-1.5 text-xs text-ink-600 line-clamp-2">{doc.description}</p>
                  )}
                </div>

                <div className="flex flex-wrap gap-1.5">
                  <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-medium ${ocr.cls}`}>
                    {ocr.label}
                  </span>
                  {doc.expiryDate && (
                    <span
                      className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold ${
                        doc.expired
                          ? 'bg-rose-50 text-rose-700 border-rose-200'
                          : soon
                          ? 'bg-amber-50 text-amber-800 border-amber-200'
                          : 'bg-lavender-50 text-ink-600 border-lavender-200'
                      }`}
                    >
                      <CalendarClock className="h-2.5 w-2.5" />
                      {doc.expired ? `Expired ${formatDate(doc.expiryDate)}` : `Exp ${formatDate(doc.expiryDate)}`}
                    </span>
                  )}
                </div>

                <div className="flex items-center justify-between border-t border-lavender-100 pt-3">
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => openPreview(doc)}
                      className="btn-secondary py-1.5 px-2.5 text-[11px]"
                    >
                      <Eye className="h-3.5 w-3.5" />
                      Preview
                    </button>
                    <button
                      type="button"
                      onClick={() => handleDownload(doc)}
                      className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                      aria-label="Download document"
                      title="Download"
                    >
                      <Download className="h-4 w-4" />
                    </button>
                  </div>
                  <div className="flex items-center gap-0.5">
                    <button
                      type="button"
                      onClick={() => openEdit(doc)}
                      className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                      aria-label="Edit metadata"
                      title="Edit"
                    >
                      <Pencil className="h-4 w-4" />
                    </button>
                    <button
                      type="button"
                      onClick={() => setDeleteTarget(doc)}
                      className="rounded-lg p-1.5 text-ink-500 hover:bg-rose-50 hover:text-rose-600"
                      aria-label="Delete document"
                      title="Delete"
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  </div>
                </div>
              </article>
            );
          })}
        </div>
      ) : (
        <div className="surface-card overflow-x-auto">
          <table className="min-w-full divide-y divide-lavender-100 text-sm">
            <thead className="bg-lavender-50/70 text-left text-xs font-semibold text-ink-600">
              <tr>
                <th className="px-4 py-3">Document</th>
                <th className="px-4 py-3">Category</th>
                <th className="px-4 py-3">Size</th>
                <th className="px-4 py-3">Expiry</th>
                <th className="px-4 py-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-lavender-100 bg-white">
              {documents.map((doc) => (
                <tr key={doc.id} className="hover:bg-lavender-50/40">
                  <td className="px-4 py-3">
                    <p className="font-semibold text-ink-900">{doc.displayName}</p>
                    <p className="text-xs text-ink-400">{doc.originalFilename}</p>
                  </td>
                  <td className="px-4 py-3"><span className="badge-soft text-[11px]">{doc.categoryLabel}</span></td>
                  <td className="px-4 py-3 text-xs text-ink-600 whitespace-nowrap">{formatBytes(doc.fileSizeBytes)}</td>
                  <td className="px-4 py-3 text-xs whitespace-nowrap">
                    {doc.expiryDate ? (
                      <span className={doc.expired ? 'text-rose-700 font-semibold' : 'text-ink-600'}>
                        {formatDate(doc.expiryDate)}
                      </span>
                    ) : '—'}
                  </td>
                  <td className="px-4 py-3 text-right whitespace-nowrap">
                    <div className="inline-flex items-center gap-1">
                      <button type="button" onClick={() => openPreview(doc)} className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"><Eye className="h-4 w-4" /></button>
                      <button type="button" onClick={() => handleDownload(doc)} className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"><Download className="h-4 w-4" /></button>
                      <button type="button" onClick={() => openEdit(doc)} className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"><Pencil className="h-4 w-4" /></button>
                      <button type="button" onClick={() => setDeleteTarget(doc)} className="rounded-lg p-1.5 text-ink-500 hover:bg-rose-50 hover:text-rose-600"><Trash2 className="h-4 w-4" /></button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {/* Upload Modal with Drag-and-Drop */}
      {uploadOpen && (
        <ModalShell title="Upload Secure Document" onClose={() => !uploading && setUploadOpen(false)}>
          {uploadError && (
            <div className="mb-4 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700" role="alert">
              {uploadError}
            </div>
          )}
          <form onSubmit={handleUploadSubmit} className="space-y-4">
            <div
              onDragOver={(e) => { e.preventDefault(); setDragActive(true); }}
              onDragLeave={() => setDragActive(false)}
              onDrop={handleDrop}
              onClick={() => fileInputRef.current?.click()}
              className={`cursor-pointer rounded-2xl border-2 border-dashed p-6 text-center transition-colors ${
                dragActive ? 'border-brand-600 bg-lavender-100/70' : 'border-lavender-300 bg-lavender-50/40 hover:bg-lavender-50'
              }`}
            >
              <input
                ref={fileInputRef}
                type="file"
                accept=".pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png"
                className="hidden"
                onChange={(e) => validateAndPickFile(e.target.files?.[0])}
              />
              <Upload className="mx-auto h-7 w-7 text-brand-700 mb-2" />
              {selectedFile ? (
                <div>
                  <p className="text-sm font-semibold text-ink-900">{selectedFile.name}</p>
                  <p className="text-xs text-ink-500 mt-0.5">{formatBytes(selectedFile.size)} • Ready to encrypt</p>
                </div>
              ) : (
                <div>
                  <p className="text-sm font-semibold text-ink-800">Drag &amp; drop a file here, or click to browse</p>
                  <p className="text-xs text-ink-500 mt-1">PDF, JPG, JPEG, PNG — max 10 MB</p>
                </div>
              )}
            </div>

            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Document name</label>
              <input
                type="text"
                maxLength={200}
                value={uploadForm.displayName}
                onChange={(e) => setUploadForm((p) => ({ ...p, displayName: e.target.value }))}
                placeholder="e.g., Electricity Bill Dec 2026"
                className="input-field"
              />
            </div>

            <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Category *</label>
                <select
                  value={uploadForm.category}
                  onChange={(e) => setUploadForm((p) => ({ ...p, category: e.target.value }))}
                  className="input-field"
                >
                  {DOCUMENT_CATEGORIES.map((c) => (
                    <option key={c.value} value={c.value}>{c.label}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Expiry date (optional)</label>
                <input
                  type="date"
                  value={uploadForm.expiryDate}
                  onChange={(e) => setUploadForm((p) => ({ ...p, expiryDate: e.target.value }))}
                  className="input-field"
                />
              </div>
            </div>

            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Description (optional)</label>
              <textarea
                rows={2}
                maxLength={500}
                value={uploadForm.description}
                onChange={(e) => setUploadForm((p) => ({ ...p, description: e.target.value }))}
                placeholder="Policy number note, reference info, etc."
                className="input-field resize-y"
              />
            </div>

            <div className="flex justify-end gap-2 border-t border-lavender-100 pt-3.5">
              <button type="button" onClick={() => setUploadOpen(false)} disabled={uploading} className="btn-secondary">Cancel</button>
              <button type="submit" disabled={uploading} className="btn-primary">
                {uploading ? 'Encrypting & uploading…' : 'Encrypt & Upload'}
              </button>
            </div>
          </form>
        </ModalShell>
      )}

      {/* Preview + OCR Modal */}
      {previewDoc && (
        <ModalShell title={previewDoc.displayName} onClose={closePreview} wide>
          <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
            <div className="inline-flex rounded-xl border border-lavender-200 bg-lavender-50 p-1">
              <button
                type="button"
                onClick={() => setPreviewTab('file')}
                className={`rounded-lg px-3 py-1.5 text-xs font-semibold ${previewTab === 'file' ? 'bg-white text-brand-800 shadow-soft' : 'text-ink-500'}`}
              >
                Document Preview
              </button>
              <button
                type="button"
                onClick={() => loadOcrForPreview(previewDoc)}
                className={`inline-flex items-center gap-1 rounded-lg px-3 py-1.5 text-xs font-semibold ${previewTab === 'ocr' ? 'bg-white text-brand-800 shadow-soft' : 'text-ink-500'}`}
              >
                <ScanText className="h-3.5 w-3.5" />
                Extracted Text (OCR)
              </button>
            </div>

            <button type="button" onClick={() => handleDownload(previewDoc)} className="btn-secondary py-1.5 px-3 text-xs">
              <Download className="h-3.5 w-3.5" />
              Download
            </button>
          </div>

          {previewTab === 'file' ? (
            <div className="rounded-xl border border-lavender-200 bg-lavender-50/40 min-h-[320px] max-h-[60vh] overflow-auto flex items-center justify-center p-2">
              {previewLoading ? (
                <LifeLoopLoader label="Decrypting preview…" />
              ) : previewError ? (
                <p className="text-xs text-rose-600 p-4">{previewError}</p>
              ) : previewDoc.fileExtension === 'pdf' ? (
                <iframe src={previewUrl} title={previewDoc.displayName} className="w-full h-[55vh] rounded-lg border-0 bg-white" />
              ) : (
                <img src={previewUrl} alt={previewDoc.displayName} className="max-w-full max-h-[56vh] rounded-lg object-contain" />
              )}
            </div>
          ) : (
            <div className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-xs text-ink-600">
                  OCR status: <strong>{ocrData?.ocrStatus || previewDoc.ocrStatus}</strong>
                </span>
                <button
                  type="button"
                  onClick={() => handleRerunOcr(previewDoc)}
                  disabled={ocrRunning || ocrLoading}
                  className="btn-secondary py-1.5 px-3 text-xs"
                >
                  <RefreshCw className={`h-3.5 w-3.5 ${ocrRunning ? 'animate-spin' : ''}`} />
                  {ocrRunning ? 'Extracting…' : 'Re-run OCR'}
                </button>
              </div>

              {/* Extracted Metadata Chips */}
              {ocrData?.metadata && (
                (ocrData.metadata.documentNumbers?.length > 0 ||
                  ocrData.metadata.dates?.length > 0 ||
                  ocrData.metadata.amounts?.length > 0 ||
                  ocrData.metadata.suggestedExpiryDate) && (
                  <div className="rounded-xl border border-brand-200/70 bg-lavender-50 p-3 space-y-2">
                    <p className="text-[11px] font-semibold text-brand-900">Detected metadata (verify before saving)</p>
                    <div className="flex flex-wrap gap-1.5">
                      {ocrData.metadata.documentNumbers?.map((num) => (
                        <span key={`doc-${num}`} className="inline-flex items-center gap-1 rounded-full border border-lavender-200 bg-white px-2.5 py-0.5 text-[11px] text-ink-700">
                          <span className="text-ink-400">Ref:</span> <strong className="text-brand-800">{num}</strong>
                        </span>
                      ))}
                      {ocrData.metadata.amounts?.map((amt) => (
                        <span key={`amt-${amt}`} className="inline-flex items-center gap-1 rounded-full border border-emerald-200 bg-white px-2.5 py-0.5 text-[11px] text-emerald-800">
                          <strong>{amt}</strong>
                        </span>
                      ))}
                      {ocrData.metadata.dates?.map((dt) => (
                        <span key={`dt-${dt}`} className="inline-flex items-center gap-1 rounded-full border border-lavender-200 bg-white px-2.5 py-0.5 text-[11px] text-ink-700">
                          <span className="text-ink-400">Date:</span> <strong>{dt}</strong>
                        </span>
                      ))}
                    </div>
                    {ocrData.metadata.suggestedExpiryDate && (
                      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-lavender-200/80 pt-2">
                        <span className="text-[11px] text-ink-700">
                          Possible expiry/due date: <strong>{ocrData.metadata.suggestedExpiryDate}</strong>
                        </span>
                        <button
                          type="button"
                          onClick={() => handleApplySuggestedExpiry(previewDoc, ocrData.metadata.suggestedExpiryDate)}
                          className="rounded-lg bg-brand-700 px-2.5 py-1 text-[11px] font-semibold text-white hover:bg-brand-800"
                        >
                          Apply expiry date
                        </button>
                      </div>
                    )}
                  </div>
                )
              )}

              <div className="rounded-xl border border-lavender-200 bg-lavender-50/50 p-4 min-h-[160px] max-h-[38vh] overflow-auto">
                {ocrLoading ? (
                  <p className="text-xs text-ink-500">Decrypting extracted OCR text…</p>
                ) : ocrData?.extractedText ? (
                  <pre className="text-xs text-ink-800 whitespace-pre-wrap font-sans leading-relaxed">{ocrData.extractedText}</pre>
                ) : (
                  <p className="text-xs text-ink-500">
                    {(ocrData?.ocrStatus || previewDoc.ocrStatus) === 'UNAVAILABLE'
                      ? (ocrStatusInfo?.installInstructions || 'Install Tesseract OCR (and Poppler for PDFs) on the server host to enable local text extraction. Your document itself is stored safely.')
                      : 'No extracted text is available for this document yet.'}
                  </p>
                )}
              </div>

              {/* Explicit Opt-In AI Question Section */}
              {ocrData?.extractedText && (
                <form onSubmit={handleAskDocument} className="rounded-xl border border-lavender-200 bg-white p-3.5 space-y-2.5">
                  <div className="flex items-center gap-1.5 text-xs font-semibold text-ink-900">
                    <Sparkles className="h-3.5 w-3.5 text-brand-700" />
                    Ask AI about this document (explicit opt-in)
                  </div>
                  <label className="flex items-start gap-2 text-[11px] text-ink-600 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={askAuthorized}
                      onChange={(e) => setAskAuthorized(e.target.checked)}
                      className="mt-0.5 rounded border-lavender-300 text-brand-700 focus:ring-brand-500"
                    />
                    <span>I authorize LIFELOOP to read this document&apos;s extracted OCR text only to answer the question below.</span>
                  </label>
                  <div className="flex gap-2">
                    <input
                      type="text"
                      maxLength={500}
                      value={askQuestion}
                      onChange={(e) => setAskQuestion(e.target.value)}
                      placeholder="e.g., What is the total amount or due date?"
                      className="input-field py-1.5 text-xs flex-1"
                    />
                    <button
                      type="submit"
                      disabled={!askAuthorized || !askQuestion.trim() || askBusy}
                      className="btn-primary py-1.5 px-3 text-xs shrink-0"
                    >
                      {askBusy ? 'Asking…' : 'Ask'}
                    </button>
                  </div>
                  {askError && <p className="text-[11px] text-rose-600" role="alert">{askError}</p>}
                  {askResult && (
                    <div className="rounded-lg border border-brand-200 bg-lavender-50 p-2.5 text-xs text-ink-800 space-y-1">
                      <p>{askResult.answer}</p>
                      <p className="text-[10px] text-ink-500">Answered via {askResult.providerUsed}</p>
                    </div>
                  )}
                </form>
              )}
            </div>
          )}
        </ModalShell>
      )}

      {/* Edit Metadata Modal */}
      {editTarget && (
        <ModalShell title="Edit document details" onClose={() => !savingEdit && setEditTarget(null)}>
          {editError && (
            <div className="mb-3 rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-700" role="alert">
              {editError}
            </div>
          )}
          <form onSubmit={handleSaveEdit} className="space-y-3.5">
            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Document name *</label>
              <input
                type="text"
                required
                value={editForm.displayName}
                onChange={(e) => setEditForm((p) => ({ ...p, displayName: e.target.value }))}
                className="input-field"
              />
            </div>
            <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Category *</label>
                <select
                  value={editForm.category}
                  onChange={(e) => setEditForm((p) => ({ ...p, category: e.target.value }))}
                  className="input-field"
                >
                  {DOCUMENT_CATEGORIES.map((c) => (
                    <option key={c.value} value={c.value}>{c.label}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Expiry date</label>
                <input
                  type="date"
                  value={editForm.expiryDate}
                  onChange={(e) => setEditForm((p) => ({ ...p, expiryDate: e.target.value }))}
                  className="input-field"
                />
              </div>
            </div>
            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Description</label>
              <textarea
                rows={2}
                value={editForm.description}
                onChange={(e) => setEditForm((p) => ({ ...p, description: e.target.value }))}
                className="input-field resize-y"
              />
            </div>
            <label className="inline-flex items-center gap-2 text-xs text-ink-700 cursor-pointer">
              <input
                type="checkbox"
                checked={editForm.archived}
                onChange={(e) => setEditForm((p) => ({ ...p, archived: e.target.checked }))}
                className="rounded border-lavender-300 text-brand-700"
              />
              Archived
            </label>
            <div className="flex justify-end gap-2 pt-2 border-t border-lavender-100">
              <button type="button" onClick={() => setEditTarget(null)} disabled={savingEdit} className="btn-secondary">Cancel</button>
              <button type="submit" disabled={savingEdit} className="btn-primary">
                {savingEdit ? 'Saving…' : 'Save changes'}
              </button>
            </div>
          </form>
        </ModalShell>
      )}

      {/* Delete Confirmation Modal */}
      {deleteTarget && (
        <ModalShell title="Delete document?" onClose={() => !deleting && setDeleteTarget(null)}>
          <p className="text-sm text-ink-600">
            Permanently remove <strong>{deleteTarget.displayName}</strong> and delete its encrypted file from storage?
          </p>
          <div className="mt-5 flex justify-end gap-2">
            <button type="button" onClick={() => setDeleteTarget(null)} disabled={deleting} className="btn-secondary py-2 text-xs">Cancel</button>
            <button
              type="button"
              onClick={handleConfirmDelete}
              disabled={deleting}
              className="rounded-xl bg-rose-600 px-4 py-2 text-xs font-semibold text-white hover:bg-rose-700 disabled:opacity-50"
            >
              {deleting ? 'Deleting…' : 'Delete'}
            </button>
          </div>
        </ModalShell>
      )}
    </div>
  );
}

function ModalShell({ title, onClose, children, wide = false }) {
  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]"
      role="dialog"
      aria-modal="true"
    >
      <div className={`surface-card w-full ${wide ? 'max-w-3xl' : 'max-w-lg'} max-h-[92vh] overflow-y-auto p-6 shadow-float animate-fade-in`}>
        <div className="flex items-center justify-between border-b border-lavender-100 pb-3 mb-4">
          <h2 className="text-lg font-bold text-ink-900 truncate pr-2">{title}</h2>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 shrink-0"
            aria-label="Close"
          >
            <X className="h-5 w-5" />
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}
