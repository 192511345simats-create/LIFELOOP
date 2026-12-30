import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Wallet,
  Plus,
  Search,
  Lock,
  RefreshCw,
  ArrowUpRight,
  ArrowDownLeft,
  History,
  Pencil,
  Trash2,
  X,
  CheckCircle2,
  AlertCircle,
  Tag,
  CalendarClock,
  IndianRupee,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';

const TABS = [
  { id: 'overview', label: 'Overview' },
  { id: 'LENT', label: 'Lent' },
  { id: 'BORROWED', label: 'Borrowed' },
  { id: 'CASHFLOW', label: 'Income & Expenses' },
];

const PAYMENT_METHODS = ['Cash', 'UPI', 'Bank Transfer', 'Card', 'Cheque', 'Other'];

const STATUS_BADGES = {
  PENDING: { label: 'Pending', cls: 'bg-amber-50 text-amber-800 border-amber-200' },
  PARTIALLY_REPAID: { label: 'Partially Repaid', cls: 'bg-lavender-100 text-brand-800 border-brand-200' },
  REPAID: { label: 'Repaid', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  COMPLETED: { label: 'Completed', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
};

function todayIso() {
  const d = new Date();
  const off = d.getTimezoneOffset();
  return new Date(d.getTime() - off * 60000).toISOString().slice(0, 10);
}

function formatINR(value) {
  const num = Number(value ?? 0);
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number.isFinite(num) ? num : 0);
}

function formatDate(iso) {
  if (!iso) return '—';
  try {
    return new Intl.DateTimeFormat('en-IN', {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
    }).format(new Date(`${iso}T00:00:00`));
  } catch {
    return iso;
  }
}

export function MoneyPage() {
  const { isAuthenticated } = useAuth();

  const [activeTab, setActiveTab] = useState('overview');
  const [summary, setSummary] = useState(null);
  const [records, setRecords] = useState([]);
  const [categories, setCategories] = useState([]);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [feedback, setFeedback] = useState(null);

  // Filters
  const [searchQuery, setSearchQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [cashflowType, setCashflowType] = useState(''); // '' | 'INCOME' | 'EXPENSE'
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [sortBy, setSortBy] = useState('date');
  const [sortDir, setSortDir] = useState('desc');

  // Record Create / Edit modal
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState({
    recordType: 'LENT',
    personName: '',
    amount: '',
    transactionDate: todayIso(),
    expectedRepaymentDate: '',
    categoryId: '',
    description: '',
    notes: '',
    paymentMethod: '',
  });
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  // Transaction Detail + Repayment History modal
  const [detail, setDetail] = useState(null); // { record, repayments }
  const [detailLoading, setDetailLoading] = useState(false);

  // Record Repayment modal
  const [repayTarget, setRepayTarget] = useState(null);
  const [repayForm, setRepayForm] = useState({
    amount: '',
    repaymentDate: todayIso(),
    paymentMethod: '',
    notes: '',
  });
  const [repayError, setRepayError] = useState('');
  const [repaySubmitting, setRepaySubmitting] = useState(false);

  // Custom Category modal
  const [catModalOpen, setCatModalOpen] = useState(false);
  const [newCatName, setNewCatName] = useState('');
  const [newCatType, setNewCatType] = useState('EXPENSE');
  const [catError, setCatError] = useState('');
  const [catSaving, setCatSaving] = useState(false);

  // Delete confirmation modal
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const showNotice = useCallback((type, text) => setFeedback({ type, text }), []);

  useEffect(() => {
    if (!feedback || feedback.type !== 'success') return undefined;
    const t = setTimeout(() => setFeedback(null), 4000);
    return () => clearTimeout(t);
  }, [feedback]);

  const loadSummaryAndCategories = useCallback(async () => {
    if (!isAuthenticated) return;
    const [sumRes, catRes] = await Promise.all([
      api.get('/money/summary'),
      api.get('/money/categories'),
    ]);
    setSummary(sumRes);
    setCategories(Array.isArray(catRes) ? catRes : []);
  }, [isAuthenticated]);

  const loadRecords = useCallback(async () => {
    if (!isAuthenticated) return;
    const params = new URLSearchParams();
    if (activeTab === 'LENT' || activeTab === 'BORROWED') {
      params.set('type', activeTab);
    } else if (activeTab === 'CASHFLOW' && cashflowType) {
      params.set('type', cashflowType);
    }
    if (searchQuery.trim()) params.set('q', searchQuery.trim());
    if (statusFilter) params.set('status', statusFilter);
    if (fromDate) params.set('from', fromDate);
    if (toDate) params.set('to', toDate);
    params.set('sortBy', sortBy);
    params.set('sortDir', sortDir);

    const list = await api.get(`/money/records?${params.toString()}`);
    const arr = Array.isArray(list) ? list : [];
    if (activeTab === 'CASHFLOW' && !cashflowType) {
      setRecords(arr.filter((r) => r.recordType === 'INCOME' || r.recordType === 'EXPENSE'));
    } else {
      setRecords(arr);
    }
  }, [isAuthenticated, activeTab, cashflowType, searchQuery, statusFilter, fromDate, toDate, sortBy, sortDir]);

  const refreshAll = useCallback(async () => {
    if (!isAuthenticated) return;
    setLoading(true);
    setLoadError('');
    try {
      await Promise.all([loadSummaryAndCategories(), loadRecords()]);
    } catch (err) {
      setLoadError(err.message || 'Could not load Money Management data.');
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated, loadSummaryAndCategories, loadRecords]);

  useEffect(() => {
    refreshAll();
  }, [refreshAll]);

  const openCreateModal = (defaultType = 'LENT') => {
    setEditingId(null);
    setForm({
      recordType: defaultType,
      personName: '',
      amount: '',
      transactionDate: todayIso(),
      expectedRepaymentDate: '',
      categoryId: '',
      description: '',
      notes: '',
      paymentMethod: '',
    });
    setFormError('');
    setEditorOpen(true);
  };

  const openEditModal = (record) => {
    setDetail(null);
    setEditingId(record.id);
    setForm({
      recordType: record.recordType,
      personName: record.personName || '',
      amount: String(record.amount),
      transactionDate: record.transactionDate || todayIso(),
      expectedRepaymentDate: record.expectedRepaymentDate || '',
      categoryId: record.categoryId ? String(record.categoryId) : '',
      description: record.description || '',
      notes: record.notes || '',
      paymentMethod: record.paymentMethod || '',
    });
    setFormError('');
    setEditorOpen(true);
  };

  const handleSaveRecord = async (e) => {
    e.preventDefault();
    const numericAmount = Number(form.amount);
    if (!Number.isFinite(numericAmount) || numericAmount <= 0) {
      setFormError('Amount must be greater than zero.');
      return;
    }
    const isLoan = form.recordType === 'LENT' || form.recordType === 'BORROWED';
    if (isLoan && !form.personName.trim()) {
      setFormError('Please enter the person name.');
      return;
    }

    setSaving(true);
    setFormError('');
    try {
      const payload = {
        recordType: form.recordType,
        personName: isLoan ? form.personName.trim() : null,
        amount: form.amount,
        transactionDate: form.transactionDate,
        expectedRepaymentDate: isLoan && form.expectedRepaymentDate ? form.expectedRepaymentDate : null,
        categoryId: !isLoan && form.categoryId ? Number(form.categoryId) : null,
        description: form.description.trim() || null,
        notes: form.notes.trim() || null,
        paymentMethod: form.paymentMethod || null,
      };
      if (editingId !== null) {
        await api.put(`/money/records/${editingId}`, payload);
        showNotice('success', 'Transaction updated.');
      } else {
        await api.post('/money/records', payload);
        showNotice('success', 'Transaction recorded.');
      }
      setEditorOpen(false);
      setEditingId(null);
      await refreshAll();
    } catch (err) {
      setFormError(err.message || 'Could not save transaction.');
    } finally {
      setSaving(false);
    }
  };

  const openDetail = async (record) => {
    setDetail({ record, repayments: [] });
    setDetailLoading(true);
    try {
      const res = await api.get(`/money/records/${record.id}`);
      setDetail(res);
    } catch (err) {
      setDetail(null);
      showNotice('error', err.message || 'Could not load transaction details.');
    } finally {
      setDetailLoading(false);
    }
  };

  const openRepaymentModal = (record) => {
    setRepayTarget(record);
    setRepayForm({
      amount: '',
      repaymentDate: todayIso(),
      paymentMethod: '',
      notes: '',
    });
    setRepayError('');
  };

  const handleRecordRepayment = async (e) => {
    e.preventDefault();
    if (!repayTarget) return;
    const numeric = Number(repayForm.amount);
    if (!Number.isFinite(numeric) || numeric <= 0) {
      setRepayError('Repayment amount must be greater than zero.');
      return;
    }
    if (numeric > Number(repayTarget.outstandingAmount)) {
      setRepayError(`Amount cannot exceed the remaining balance of ${formatINR(repayTarget.outstandingAmount)}.`);
      return;
    }

    setRepaySubmitting(true);
    setRepayError('');
    try {
      const idempKey = `ui-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
      const updated = await api.post(`/money/records/${repayTarget.id}/repayments`, {
        amount: repayForm.amount,
        repaymentDate: repayForm.repaymentDate,
        paymentMethod: repayForm.paymentMethod || null,
        notes: repayForm.notes.trim() || null,
        idempotencyKey: idempKey,
      });
      setRepayTarget(null);
      if (detail?.record?.id === updated.record.id) {
        setDetail(updated);
      }
      await refreshAll();
      showNotice('success', `Repayment recorded. Remaining balance: ${formatINR(updated.record.outstandingAmount)}.`);
    } catch (err) {
      setRepayError(err.message || 'Could not record repayment.');
    } finally {
      setRepaySubmitting(false);
    }
  };

  const handleCreateCategory = async (e) => {
    e.preventDefault();
    if (!newCatName.trim()) {
      setCatError('Category name is required.');
      return;
    }
    setCatSaving(true);
    setCatError('');
    try {
      await api.post('/money/categories', { name: newCatName.trim(), categoryType: newCatType });
      setNewCatName('');
      await loadSummaryAndCategories();
      showNotice('success', 'Custom category added.');
    } catch (err) {
      setCatError(err.message || 'Could not add category.');
    } finally {
      setCatSaving(false);
    }
  };

  const handleDeleteCategory = async (id) => {
    try {
      await api.delete(`/money/categories/${id}`);
      await loadSummaryAndCategories();
      showNotice('success', 'Custom category deleted.');
    } catch (err) {
      showNotice('error', err.message || 'Could not delete category.');
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await api.delete(`/money/records/${deleteTarget.id}`);
      if (detail?.record?.id === deleteTarget.id) setDetail(null);
      setDeleteTarget(null);
      await refreshAll();
      showNotice('success', 'Transaction deleted.');
    } catch (err) {
      showNotice('error', err.message || 'Could not delete transaction.');
    } finally {
      setDeleting(false);
    }
  };

  const matchingCategories = useMemo(() => {
    if (form.recordType === 'INCOME') return categories.filter((c) => c.categoryType === 'INCOME');
    if (form.recordType === 'EXPENSE') return categories.filter((c) => c.categoryType === 'EXPENSE');
    return [];
  }, [categories, form.recordType]);

  const isLoanForm = form.recordType === 'LENT' || form.recordType === 'BORROWED';

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Wallet className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Money Management</h1>
            <p className="mt-1 text-sm text-ink-500">
              Track money lent, borrowed, partial repayments, income, and everyday expenses.
            </p>
          </div>
        </div>
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <Lock className="h-8 w-8 text-brand-700 mb-3" />
          <h2 className="text-base font-semibold text-ink-900">Sign in to manage your money</h2>
          <p className="mt-1.5 max-w-sm text-sm text-ink-500">
            All financial records are stored with exact BigDecimal precision and isolated to your account.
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
            <Wallet className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Money Management</h1>
            <p className="mt-1 text-sm text-ink-500">
              Money lent, borrowed, partial repayment history, income, and expenses.
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2 self-start sm:self-auto">
          <button
            type="button"
            onClick={() => setCatModalOpen(true)}
            className="btn-secondary py-2 px-3 text-xs"
          >
            <Tag className="h-3.5 w-3.5" />
            Categories
          </button>
          <button
            type="button"
            onClick={refreshAll}
            disabled={loading}
            className="btn-secondary py-2 px-2.5"
            aria-label="Refresh money records"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          <button
            type="button"
            onClick={() =>
              openCreateModal(
                activeTab === 'BORROWED' ? 'BORROWED' : activeTab === 'CASHFLOW' ? 'EXPENSE' : 'LENT'
              )
            }
            className="btn-primary py-2 px-3.5 text-xs"
          >
            <Plus className="h-4 w-4" />
            Add Transaction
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

      {/* Navigation Tabs */}
      <div className="inline-flex flex-wrap gap-1 rounded-2xl border border-lavender-200 bg-white p-1.5 shadow-soft">
        {TABS.map((t) => (
          <button
            key={t.id}
            type="button"
            onClick={() => {
              setActiveTab(t.id);
              setStatusFilter('');
              setCashflowType('');
            }}
            className={`rounded-xl px-4 py-2 text-xs font-semibold transition-colors sm:text-sm ${
              activeTab === t.id
                ? 'bg-brand-700 text-white shadow-soft'
                : 'text-ink-600 hover:bg-lavender-50 hover:text-brand-800'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {loading && !summary ? (
        <div className="surface-card">
          <LifeLoopLoader label="Loading your financial records…" />
        </div>
      ) : loadError ? (
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center" role="alert">
          <AlertCircle className="h-6 w-6 text-rose-600 mb-2" />
          <p className="text-sm font-semibold text-ink-900">Could not load Money Management</p>
          <p className="mt-1 text-xs text-ink-500">{loadError}</p>
          <button type="button" onClick={refreshAll} className="btn-secondary mt-4 text-xs py-2">Try again</button>
        </div>
      ) : activeTab === 'overview' && summary ? (
        <div className="space-y-6">
          {/* Primary Lending / Borrowing KPIs */}
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <SummaryCard label="Total money lent" value={formatINR(summary.totalLent)} sub={`Received back: ${formatINR(summary.totalReceivedBack)}`} />
            <SummaryCard label="Outstanding to receive" value={formatINR(summary.outstandingToReceive)} accent="emerald" sub="Pending from others" />
            <SummaryCard label="Total money borrowed" value={formatINR(summary.totalBorrowed)} sub={`Repaid: ${formatINR(summary.totalRepaid)}`} />
            <SummaryCard label="Outstanding to pay" value={formatINR(summary.outstandingToPay)} accent={Number(summary.outstandingToPay) > 0 ? 'amber' : 'neutral'} sub="Pending to pay back" />
            <SummaryCard label="Total income" value={formatINR(summary.totalIncome)} sub="All recorded income" />
            <SummaryCard label="Total expenses" value={formatINR(summary.totalExpense)} sub={`Net cash flow: ${formatINR(summary.netCashFlow)}`} />
          </div>

          {/* Quick Actions Row */}
          <div className="flex flex-wrap gap-2.5">
            <button type="button" onClick={() => openCreateModal('LENT')} className="btn-secondary text-xs py-2">
              <ArrowUpRight className="h-4 w-4 text-emerald-700" />
              Record Money Lent
            </button>
            <button type="button" onClick={() => openCreateModal('BORROWED')} className="btn-secondary text-xs py-2">
              <ArrowDownLeft className="h-4 w-4 text-amber-700" />
              Record Money Borrowed
            </button>
            <button type="button" onClick={() => openCreateModal('INCOME')} className="btn-secondary text-xs py-2">
              <Plus className="h-4 w-4 text-brand-700" />
              Add Income
            </button>
            <button type="button" onClick={() => openCreateModal('EXPENSE')} className="btn-secondary text-xs py-2">
              <Plus className="h-4 w-4 text-rose-600" />
              Add Expense
            </button>
          </div>

          {/* Recent Transactions & Upcoming Repayments */}
          <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
            <div className="surface-card p-5 space-y-3.5">
              <div className="flex items-center justify-between border-b border-lavender-100 pb-3">
                <h2 className="text-base font-semibold text-ink-900">Recent transactions</h2>
                <button type="button" onClick={() => setActiveTab('LENT')} className="text-xs font-semibold text-brand-700 hover:text-brand-900">
                  View all
                </button>
              </div>
              {summary.recentTransactions.length === 0 ? (
                <p className="py-8 text-center text-xs text-ink-500">No financial transactions recorded yet.</p>
              ) : (
                <ul className="divide-y divide-lavender-100">
                  {summary.recentTransactions.map((r) => (
                    <li key={r.id} className="flex items-center justify-between gap-3 py-2.5">
                      <button type="button" onClick={() => openDetail(r)} className="text-left min-w-0 flex-1 hover:text-brand-800">
                        <p className="truncate text-sm font-medium text-ink-900">
                          {r.personName || r.categoryName || r.recordType}
                        </p>
                        <p className="truncate text-xs text-ink-500">
                          {r.recordType} • {formatDate(r.transactionDate)}
                          {r.description ? ` • ${r.description}` : ''}
                        </p>
                      </button>
                      <div className="text-right shrink-0">
                        <p className="text-sm font-semibold text-ink-900">{formatINR(r.amount)}</p>
                        <StatusBadge status={r.status} />
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </div>

            <div className="surface-card p-5 space-y-3.5">
              <div className="flex items-center justify-between border-b border-lavender-100 pb-3">
                <div className="flex items-center gap-2">
                  <CalendarClock className="h-4 w-4 text-brand-700" />
                  <h2 className="text-base font-semibold text-ink-900">Upcoming repayments</h2>
                </div>
                <Link to="/reminders" className="text-xs font-semibold text-brand-700 hover:text-brand-900">
                  Reminders
                </Link>
              </div>
              {summary.upcomingRepayments.length === 0 ? (
                <p className="py-8 text-center text-xs text-ink-500">No upcoming repayment dates saved.</p>
              ) : (
                <ul className="divide-y divide-lavender-100">
                  {summary.upcomingRepayments.map((r) => (
                    <li key={r.id} className="flex items-center justify-between gap-3 py-2.5">
                      <button type="button" onClick={() => openDetail(r)} className="text-left min-w-0 flex-1">
                        <p className="truncate text-sm font-medium text-ink-900">
                          {r.recordType === 'LENT' ? `Collect from ${r.personName}` : `Pay ${r.personName}`}
                        </p>
                        <p className="text-xs text-ink-500">Due {formatDate(r.expectedRepaymentDate)}</p>
                      </button>
                      <div className="text-right shrink-0">
                        <p className="text-sm font-semibold text-brand-800">{formatINR(r.outstandingAmount)}</p>
                        <button
                          type="button"
                          onClick={() => openRepaymentModal(r)}
                          className="text-[11px] font-semibold text-brand-700 hover:underline"
                        >
                          Record payment
                        </button>
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </div>
        </div>
      ) : (
        /* Filtered Table View: Lent / Borrowed / Income & Expenses */
        <div className="space-y-4">
          <div className="surface-card p-4 space-y-3">
            <div className="flex flex-col gap-3 md:flex-row md:items-center">
              <div className="relative flex-1">
                <Search className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-400" />
                <input
                  type="search"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="Search by person, description, or category…"
                  className="input-field pl-10 py-2"
                />
              </div>

              {activeTab === 'CASHFLOW' ? (
                <select
                  value={cashflowType}
                  onChange={(e) => setCashflowType(e.target.value)}
                  className="input-field md:w-44 py-2"
                >
                  <option value="">Income &amp; Expenses</option>
                  <option value="INCOME">Income only</option>
                  <option value="EXPENSE">Expenses only</option>
                </select>
              ) : (
                <select
                  value={statusFilter}
                  onChange={(e) => setStatusFilter(e.target.value)}
                  className="input-field md:w-44 py-2"
                >
                  <option value="">All statuses</option>
                  <option value="PENDING">Pending</option>
                  <option value="PARTIALLY_REPAID">Partially Repaid</option>
                  <option value="REPAID">Repaid</option>
                </select>
              )}

              <select
                value={`${sortBy}:${sortDir}`}
                onChange={(e) => {
                  const [sb, sd] = e.target.value.split(':');
                  setSortBy(sb);
                  setSortDir(sd);
                }}
                className="input-field md:w-48 py-2"
              >
                <option value="date:desc">Newest first</option>
                <option value="date:asc">Oldest first</option>
                <option value="amount:desc">Highest amount</option>
                <option value="amount:asc">Lowest amount</option>
              </select>
            </div>

            <div className="flex flex-wrap items-center gap-2 text-xs">
              <label className="inline-flex items-center gap-1.5 text-ink-600">
                <span>From</span>
                <input
                  type="date"
                  value={fromDate}
                  onChange={(e) => setFromDate(e.target.value)}
                  className="input-field py-1.5 px-2.5 text-xs w-auto"
                />
              </label>
              <label className="inline-flex items-center gap-1.5 text-ink-600">
                <span>To</span>
                <input
                  type="date"
                  value={toDate}
                  onChange={(e) => setToDate(e.target.value)}
                  className="input-field py-1.5 px-2.5 text-xs w-auto"
                />
              </label>
              {(searchQuery || statusFilter || cashflowType || fromDate || toDate) && (
                <button
                  type="button"
                  onClick={() => {
                    setSearchQuery('');
                    setStatusFilter('');
                    setCashflowType('');
                    setFromDate('');
                    setToDate('');
                  }}
                  className="text-xs font-semibold text-brand-700 hover:underline ml-2"
                >
                  Clear filters
                </button>
              )}
            </div>
          </div>

          {records.length === 0 ? (
            <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
              <IndianRupee className="h-7 w-7 text-ink-400 mb-2" />
              <p className="text-base font-semibold text-ink-900">No records found</p>
              <p className="mt-1 text-sm text-ink-500">
                Add a new transaction or adjust your filters.
              </p>
              <button
                type="button"
                onClick={() =>
                  openCreateModal(
                    activeTab === 'BORROWED' ? 'BORROWED' : activeTab === 'CASHFLOW' ? 'EXPENSE' : 'LENT'
                  )
                }
                className="btn-primary mt-4 text-xs py-2"
              >
                <Plus className="h-4 w-4" />
                Add Transaction
              </button>
            </div>
          ) : (
            <div className="surface-card overflow-x-auto">
              <table className="min-w-full divide-y divide-lavender-100 text-sm">
                <thead className="bg-lavender-50/70 text-left text-xs font-semibold text-ink-600">
                  <tr>
                    <th className="px-4 py-3">{activeTab === 'CASHFLOW' ? 'Category / Description' : 'Person / Purpose'}</th>
                    <th className="px-4 py-3">Date</th>
                    <th className="px-4 py-3 text-right">Amount</th>
                    {activeTab !== 'CASHFLOW' && <th className="px-4 py-3 text-right">Paid</th>}
                    {activeTab !== 'CASHFLOW' && <th className="px-4 py-3 text-right">Remaining</th>}
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-lavender-100 bg-white">
                  {records.map((r) => (
                    <tr key={r.id} className="hover:bg-lavender-50/40 transition-colors">
                      <td className="px-4 py-3">
                        <button type="button" onClick={() => openDetail(r)} className="text-left group">
                          <p className="font-semibold text-ink-900 group-hover:text-brand-800">
                            {activeTab === 'CASHFLOW'
                              ? r.categoryName || r.recordType
                              : r.personName}
                          </p>
                          {r.description && <p className="text-xs text-ink-500 truncate max-w-xs">{r.description}</p>}
                        </button>
                      </td>
                      <td className="px-4 py-3 text-xs text-ink-600 whitespace-nowrap">
                        <div>{formatDate(r.transactionDate)}</div>
                        {r.expectedRepaymentDate && (
                          <div className="text-[11px] text-ink-400">Due {formatDate(r.expectedRepaymentDate)}</div>
                        )}
                      </td>
                      <td className="px-4 py-3 text-right font-semibold text-ink-900 whitespace-nowrap">
                        {formatINR(r.amount)}
                      </td>
                      {activeTab !== 'CASHFLOW' && (
                        <td className="px-4 py-3 text-right text-emerald-700 whitespace-nowrap">
                          {formatINR(r.repaidAmount)}
                        </td>
                      )}
                      {activeTab !== 'CASHFLOW' && (
                        <td className="px-4 py-3 text-right font-semibold text-brand-800 whitespace-nowrap">
                          {formatINR(r.outstandingAmount)}
                        </td>
                      )}
                      <td className="px-4 py-3 whitespace-nowrap">
                        <StatusBadge status={r.status} />
                      </td>
                      <td className="px-4 py-3 text-right whitespace-nowrap">
                        <div className="inline-flex items-center gap-1">
                          {(r.recordType === 'LENT' || r.recordType === 'BORROWED') && r.status !== 'REPAID' && (
                            <button
                              type="button"
                              onClick={() => openRepaymentModal(r)}
                              className="rounded-lg bg-lavender-100 px-2.5 py-1 text-[11px] font-semibold text-brand-800 hover:bg-lavender-200/70"
                            >
                              Repay
                            </button>
                          )}
                          <button
                            type="button"
                            onClick={() => openDetail(r)}
                            className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                            aria-label="View details and repayment history"
                            title="History & Details"
                          >
                            <History className="h-4 w-4" />
                          </button>
                          <button
                            type="button"
                            onClick={() => openEditModal(r)}
                            className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100 hover:text-brand-700"
                            aria-label="Edit transaction"
                          >
                            <Pencil className="h-4 w-4" />
                          </button>
                          <button
                            type="button"
                            onClick={() => setDeleteTarget(r)}
                            className="rounded-lg p-1.5 text-ink-500 hover:bg-rose-50 hover:text-rose-600"
                            aria-label="Delete transaction"
                          >
                            <Trash2 className="h-4 w-4" />
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {/* Add / Edit Transaction Modal */}
      {editorOpen && (
        <ModalShell
          title={editingId !== null ? 'Edit transaction' : 'Add transaction'}
          onClose={() => !saving && setEditorOpen(false)}
        >
          {formError && (
            <div className="mb-4 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700" role="alert">
              {formError}
            </div>
          )}
          <form onSubmit={handleSaveRecord} className="space-y-3.5">
            <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Type *</label>
                <select
                  value={form.recordType}
                  disabled={editingId !== null}
                  onChange={(e) => setForm((p) => ({ ...p, recordType: e.target.value, categoryId: '' }))}
                  className="input-field disabled:bg-lavender-50"
                >
                  <option value="LENT">Money Lent</option>
                  <option value="BORROWED">Money Borrowed</option>
                  <option value="INCOME">Income</option>
                  <option value="EXPENSE">Expense</option>
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Amount (₹) *</label>
                <input
                  type="number"
                  step="0.01"
                  min="0.01"
                  required
                  value={form.amount}
                  onChange={(e) => setForm((p) => ({ ...p, amount: e.target.value }))}
                  placeholder="0.00"
                  className="input-field"
                />
              </div>
            </div>

            {isLoanForm ? (
              <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Person name *</label>
                  <input
                    type="text"
                    required
                    value={form.personName}
                    onChange={(e) => setForm((p) => ({ ...p, personName: e.target.value }))}
                    placeholder="e.g., Rahul"
                    className="input-field"
                  />
                </div>
                <div>
                  <label className="block text-xs font-medium text-ink-700 mb-1">Expected repayment date</label>
                  <input
                    type="date"
                    value={form.expectedRepaymentDate}
                    onChange={(e) => setForm((p) => ({ ...p, expectedRepaymentDate: e.target.value }))}
                    className="input-field"
                  />
                </div>
              </div>
            ) : (
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Category</label>
                <select
                  value={form.categoryId}
                  onChange={(e) => setForm((p) => ({ ...p, categoryId: e.target.value }))}
                  className="input-field"
                >
                  <option value="">Select category (optional)</option>
                  {matchingCategories.map((c) => (
                    <option key={c.id} value={c.id}>{c.name}</option>
                  ))}
                </select>
              </div>
            )}

            <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Date *</label>
                <input
                  type="date"
                  required
                  value={form.transactionDate}
                  onChange={(e) => setForm((p) => ({ ...p, transactionDate: e.target.value }))}
                  className="input-field"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Payment method</label>
                <select
                  value={form.paymentMethod}
                  onChange={(e) => setForm((p) => ({ ...p, paymentMethod: e.target.value }))}
                  className="input-field"
                >
                  <option value="">Optional</option>
                  {PAYMENT_METHODS.map((m) => (
                    <option key={m} value={m}>{m}</option>
                  ))}
                </select>
              </div>
            </div>

            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Purpose / Description</label>
              <input
                type="text"
                maxLength={255}
                value={form.description}
                onChange={(e) => setForm((p) => ({ ...p, description: e.target.value }))}
                placeholder="e.g., Medical help, monthly groceries"
                className="input-field"
              />
            </div>

            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Notes</label>
              <textarea
                rows={2}
                value={form.notes}
                onChange={(e) => setForm((p) => ({ ...p, notes: e.target.value }))}
                placeholder="Optional notes"
                className="input-field resize-y"
              />
            </div>

            <div className="flex justify-end gap-2 border-t border-lavender-100 pt-4">
              <button type="button" onClick={() => setEditorOpen(false)} disabled={saving} className="btn-secondary">
                Cancel
              </button>
              <button type="submit" disabled={saving} className="btn-primary">
                {saving ? 'Saving…' : editingId !== null ? 'Save changes' : 'Save transaction'}
              </button>
            </div>
          </form>
        </ModalShell>
      )}

      {/* Transaction Detail & Repayment History Modal */}
      {detail && (
        <ModalShell
          title={detail.record.personName || detail.record.categoryName || detail.record.recordType}
          onClose={() => setDetail(null)}
        >
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <span className="badge-soft text-xs">{detail.record.recordType}</span>
                <StatusBadge status={detail.record.status} />
              </div>
              <span className="text-xs text-ink-500">{formatDate(detail.record.transactionDate)}</span>
            </div>

            <div className="grid grid-cols-3 gap-2 rounded-xl border border-lavender-200 bg-lavender-50/70 p-3 text-center">
              <div>
                <p className="text-[11px] text-ink-500">Original</p>
                <p className="text-sm font-bold text-ink-900">{formatINR(detail.record.amount)}</p>
              </div>
              <div>
                <p className="text-[11px] text-ink-500">Paid</p>
                <p className="text-sm font-bold text-emerald-700">{formatINR(detail.record.repaidAmount)}</p>
              </div>
              <div>
                <p className="text-[11px] text-ink-500">Remaining</p>
                <p className="text-sm font-bold text-brand-800">{formatINR(detail.record.outstandingAmount)}</p>
              </div>
            </div>

            {(detail.record.description || detail.record.notes || detail.record.paymentMethod || detail.record.expectedRepaymentDate) && (
              <div className="space-y-1 text-xs text-ink-600">
                {detail.record.description && <p><strong>Purpose:</strong> {detail.record.description}</p>}
                {detail.record.paymentMethod && <p><strong>Method:</strong> {detail.record.paymentMethod}</p>}
                {detail.record.expectedRepaymentDate && <p><strong>Expected repayment:</strong> {formatDate(detail.record.expectedRepaymentDate)}</p>}
                {detail.record.notes && <p className="whitespace-pre-wrap"><strong>Notes:</strong> {detail.record.notes}</p>}
              </div>
            )}

            {(detail.record.recordType === 'LENT' || detail.record.recordType === 'BORROWED') && (
              <div className="border-t border-lavender-100 pt-3 space-y-2.5">
                <div className="flex items-center justify-between">
                  <h3 className="text-sm font-semibold text-ink-900">Repayment history</h3>
                  {detail.record.status !== 'REPAID' && (
                    <button
                      type="button"
                      onClick={() => openRepaymentModal(detail.record)}
                      className="btn-primary py-1.5 px-3 text-xs"
                    >
                      + Record Repayment
                    </button>
                  )}
                </div>

                {detailLoading ? (
                  <p className="text-xs text-ink-400">Loading history…</p>
                ) : detail.repayments.length === 0 ? (
                  <p className="rounded-xl bg-lavender-50 p-3 text-center text-xs text-ink-500">
                    No repayments recorded yet.
                  </p>
                ) : (
                  <ul className="divide-y divide-lavender-100 rounded-xl border border-lavender-200 bg-white">
                    {detail.repayments.map((rp) => (
                      <li key={rp.id} className="flex items-center justify-between gap-2 px-3 py-2.5 text-xs">
                        <div>
                          <p className="font-semibold text-ink-900">{formatINR(rp.amount)}</p>
                          <p className="text-ink-500">
                            {formatDate(rp.repaymentDate)}
                            {rp.paymentMethod ? ` • ${rp.paymentMethod}` : ''}
                            {rp.notes ? ` • ${rp.notes}` : ''}
                          </p>
                        </div>
                        <span className="text-[11px] font-medium text-emerald-700">Recorded</span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            )}

            <div className="flex justify-between items-center border-t border-lavender-100 pt-3 text-xs">
              <Link to="/reminders" className="text-brand-700 font-semibold hover:underline">
                Financial reminders (Phase 4)
              </Link>
              <button type="button" onClick={() => openEditModal(detail.record)} className="btn-secondary py-1.5 px-3 text-xs">
                Edit
              </button>
            </div>
          </div>
        </ModalShell>
      )}

      {/* Record Repayment Modal */}
      {repayTarget && (
        <ModalShell
          title={`Record repayment — ${repayTarget.personName}`}
          onClose={() => !repaySubmitting && setRepayTarget(null)}
        >
          <p className="text-xs text-ink-500 mb-3">
            Outstanding balance: <strong className="text-brand-800">{formatINR(repayTarget.outstandingAmount)}</strong>
          </p>
          {repayError && (
            <div className="mb-3 rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-700" role="alert">
              {repayError}
            </div>
          )}
          <form onSubmit={handleRecordRepayment} className="space-y-3.5">
            <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Amount (₹) *</label>
                <input
                  type="number"
                  step="0.01"
                  min="0.01"
                  max={repayTarget.outstandingAmount}
                  required
                  value={repayForm.amount}
                  onChange={(e) => setRepayForm((p) => ({ ...p, amount: e.target.value }))}
                  className="input-field"
                />
                <button
                  type="button"
                  onClick={() => setRepayForm((p) => ({ ...p, amount: String(repayTarget.outstandingAmount) }))}
                  className="mt-1 text-[11px] font-semibold text-brand-700 hover:underline"
                >
                  Fill full balance
                </button>
              </div>
              <div>
                <label className="block text-xs font-medium text-ink-700 mb-1">Date *</label>
                <input
                  type="date"
                  required
                  value={repayForm.repaymentDate}
                  onChange={(e) => setRepayForm((p) => ({ ...p, repaymentDate: e.target.value }))}
                  className="input-field"
                />
              </div>
            </div>
            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Payment method</label>
              <select
                value={repayForm.paymentMethod}
                onChange={(e) => setRepayForm((p) => ({ ...p, paymentMethod: e.target.value }))}
                className="input-field"
              >
                <option value="">Optional</option>
                {PAYMENT_METHODS.map((m) => (
                  <option key={m} value={m}>{m}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-ink-700 mb-1">Notes</label>
              <textarea
                rows={2}
                value={repayForm.notes}
                onChange={(e) => setRepayForm((p) => ({ ...p, notes: e.target.value }))}
                className="input-field resize-y"
              />
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button type="button" onClick={() => setRepayTarget(null)} disabled={repaySubmitting} className="btn-secondary">
                Cancel
              </button>
              <button type="submit" disabled={repaySubmitting} className="btn-primary">
                {repaySubmitting ? 'Recording…' : 'Record Repayment'}
              </button>
            </div>
          </form>
        </ModalShell>
      )}

      {/* Custom Categories Modal */}
      {catModalOpen && (
        <ModalShell title="Income & Expense Categories" onClose={() => setCatModalOpen(false)}>
          <form onSubmit={handleCreateCategory} className="flex flex-col gap-2 sm:flex-row mb-4">
            <input
              type="text"
              value={newCatName}
              onChange={(e) => setNewCatName(e.target.value)}
              placeholder="New category name"
              className="input-field flex-1 py-2"
            />
            <select
              value={newCatType}
              onChange={(e) => setNewCatType(e.target.value)}
              className="input-field sm:w-32 py-2"
            >
              <option value="EXPENSE">Expense</option>
              <option value="INCOME">Income</option>
            </select>
            <button type="submit" disabled={catSaving} className="btn-primary py-2 px-4 text-xs">
              Add
            </button>
          </form>
          {catError && <p className="mb-3 text-xs text-rose-600">{catError}</p>}

          <ul className="max-h-64 overflow-y-auto divide-y divide-lavender-100 rounded-xl border border-lavender-200">
            {categories.map((c) => (
              <li key={c.id} className="flex items-center justify-between px-3 py-2 text-xs">
                <div className="flex items-center gap-2">
                  <span className="font-medium text-ink-900">{c.name}</span>
                  <span className="badge-soft text-[10px] py-0.5">{c.categoryType}</span>
                </div>
                {c.builtIn ? (
                  <span className="text-[10px] text-ink-400">Built-in</span>
                ) : (
                  <button
                    type="button"
                    onClick={() => handleDeleteCategory(c.id)}
                    className="text-rose-600 hover:underline font-medium"
                  >
                    Delete
                  </button>
                )}
              </li>
            ))}
          </ul>
        </ModalShell>
      )}

      {/* Delete Confirmation Modal */}
      {deleteTarget && (
        <ModalShell title="Delete transaction?" onClose={() => !deleting && setDeleteTarget(null)}>
          <p className="text-sm text-ink-600">
            Remove <strong>{deleteTarget.personName || deleteTarget.description || deleteTarget.recordType}</strong> ({formatINR(deleteTarget.amount)})?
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
        </ModalShell>
      )}
    </div>
  );
}

function SummaryCard({ label, value, sub, accent = 'neutral' }) {
  const valClass =
    accent === 'emerald'
      ? 'text-emerald-700'
      : accent === 'amber'
      ? 'text-amber-700'
      : 'text-ink-900';
  return (
    <div className="surface-card p-5 space-y-1">
      <p className="text-xs font-medium text-ink-500">{label}</p>
      <p className={`text-2xl font-bold tracking-tight ${valClass}`}>{value}</p>
      {sub && <p className="text-xs text-ink-400">{sub}</p>}
    </div>
  );
}

function StatusBadge({ status }) {
  const meta = STATUS_BADGES[status] || { label: status, cls: 'bg-lavender-100 text-ink-700 border-lavender-200' };
  return (
    <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[10px] font-semibold ${meta.cls}`}>
      {meta.label}
    </span>
  );
}

function ModalShell({ title, onClose, children }) {
  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]"
      role="dialog"
      aria-modal="true"
    >
      <div className="surface-card w-full max-w-lg max-h-[90vh] overflow-y-auto p-6 shadow-float animate-fade-in">
        <div className="flex items-center justify-between border-b border-lavender-100 pb-3 mb-4">
          <h2 className="text-lg font-bold text-ink-900">{title}</h2>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100"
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
