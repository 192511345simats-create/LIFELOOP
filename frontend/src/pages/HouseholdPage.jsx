import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Home,
  Plus,
  Search,
  Wrench,
  Pencil,
  Trash2,
  X,
  Lock,
  RefreshCw,
  CheckCircle2,
  AlertCircle,
  ShieldCheck,
  BellRing,
  FileText,
  Users,
  CalendarClock,
  Receipt,
  Check,
} from 'lucide-react';
import { api } from '../services/api';
import { useAuth } from '../context/AuthContext';
import { LifeLoopLoader } from '../components/brand/LifeLoopLogo';

const ASSET_CATEGORIES = [
  { value: 'APPLIANCE', label: 'Appliance' },
  { value: 'ELECTRONICS', label: 'Electronics' },
  { value: 'VEHICLE', label: 'Vehicle' },
  { value: 'FURNITURE', label: 'Furniture' },
  { value: 'PROPERTY', label: 'Property' },
  { value: 'OTHER', label: 'Other' },
];

const ITEM_TYPES = [
  { value: 'BILL', label: 'Bill' },
  { value: 'SUBSCRIPTION', label: 'Subscription' },
  { value: 'MAINTENANCE', label: 'Maintenance' },
  { value: 'TASK', label: 'Task' },
];

const RECURRENCES = ['ONCE', 'WEEKLY', 'MONTHLY', 'QUARTERLY', 'YEARLY'];
const REPAIR_STATUSES = ['PENDING', 'SCHEDULED', 'COMPLETED', 'CANCELLED'];

function formatInr(val) {
  const num = Number(val || 0);
  return new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2 }).format(num);
}

const EMPTY_ASSET = {
  name: '', category: 'APPLIANCE', brand: '', model: '', serialNumber: '',
  purchaseDate: '', purchasePrice: '', warrantyExpiryDate: '', seller: '', notes: '',
  invoiceDocumentId: '', warrantyDocumentId: '', householdId: '',
  sharedWithHousehold: false, createWarrantyReminder: false, warrantyReminderDaysBefore: 30,
};

const EMPTY_ITEM = {
  itemType: 'BILL', title: '', description: '', amount: '', dueDate: '',
  recurrenceType: 'MONTHLY', status: 'PENDING', householdId: '', assignedToUserId: '',
  sharedWithHousehold: false, createReminder: false,
};

export function HouseholdPage() {
  const { isAuthenticated } = useAuth();
  const [tab, setTab] = useState('assets'); // assets | items | repairs

  const [summary, setSummary] = useState(null);
  const [assets, setAssets] = useState([]);
  const [items, setItems] = useState([]);
  const [pendingRepairs, setPendingRepairs] = useState([]);
  const [households, setHouseholds] = useState([]);
  const [householdMembers, setHouseholdMembers] = useState([]);
  const [documents, setDocuments] = useState([]);

  const [loading, setLoading] = useState(false);
  const [feedback, setFeedback] = useState(null);

  // Filters
  const [searchQ, setSearchQ] = useState('');
  const [catFilter, setCatFilter] = useState('');
  const [expiringOnly, setExpiringOnly] = useState(false);
  const [sortBy, setSortBy] = useState('recent');
  const [itemTypeFilter, setItemTypeFilter] = useState('');

  // Asset modal
  const [assetModalOpen, setAssetModalOpen] = useState(false);
  const [editingAssetId, setEditingAssetId] = useState(null);
  const [assetForm, setAssetForm] = useState(EMPTY_ASSET);
  const [savingAsset, setSavingAsset] = useState(false);

  // Repair modal
  const [repairAsset, setRepairAsset] = useState(null);
  const [assetRepairs, setAssetRepairs] = useState([]);
  const [repairForm, setRepairForm] = useState({
    title: '', description: '', serviceDate: new Date().toISOString().slice(0, 10),
    cost: '', serviceProvider: '', status: 'PENDING', nextServiceDate: '', createNextServiceReminder: false,
  });
  const [savingRepair, setSavingRepair] = useState(false);

  // Item modal
  const [itemModalOpen, setItemModalOpen] = useState(false);
  const [editingItemId, setEditingItemId] = useState(null);
  const [itemForm, setItemForm] = useState(EMPTY_ITEM);
  const [savingItem, setSavingItem] = useState(false);

  const showNotice = useCallback((type, text) => setFeedback({ type, text }), []);

  const loadAll = useCallback(async () => {
    if (!isAuthenticated) return;
    setLoading(true);
    try {
      const params = new URLSearchParams();
      if (searchQ.trim()) params.set('q', searchQ.trim());
      if (catFilter) params.set('category', catFilter);
      if (expiringOnly) params.set('expiringSoon', 'true');
      if (sortBy) params.set('sortBy', sortBy);

      const itemParams = new URLSearchParams();
      if (searchQ.trim()) itemParams.set('q', searchQ.trim());
      if (itemTypeFilter) itemParams.set('type', itemTypeFilter);

      const [sum, aList, iList, pRep, hList, dList] = await Promise.all([
        api.get('/household/summary'),
        api.get(`/household/assets?${params.toString()}`),
        api.get(`/household/items?${itemParams.toString()}`),
        api.get('/household/repairs/pending'),
        api.get('/family/households').catch(() => []),
        api.get('/documents?archived=false').catch(() => []),
      ]);
      setSummary(sum);
      setAssets(Array.isArray(aList) ? aList : []);
      setItems(Array.isArray(iList) ? iList : []);
      setPendingRepairs(Array.isArray(pRep) ? pRep : []);
      setHouseholds(Array.isArray(hList) ? hList : []);
      setDocuments(Array.isArray(dList) ? dList : []);
    } catch (err) {
      showNotice('error', err.message || 'Could not load household data.');
    } finally {
      setLoading(false);
    }
  }, [isAuthenticated, searchQ, catFilter, expiringOnly, sortBy, itemTypeFilter, showNotice]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  // Load members when choosing a household inside the Item modal
  useEffect(() => {
    if (!itemModalOpen || !itemForm.householdId) {
      setHouseholdMembers([]);
      return;
    }
    api.get(`/family/households/${itemForm.householdId}`)
      .then((detail) => setHouseholdMembers(detail?.members || []))
      .catch(() => setHouseholdMembers([]));
  }, [itemModalOpen, itemForm.householdId]);

  const openNewAsset = () => {
    setEditingAssetId(null);
    setAssetForm({ ...EMPTY_ASSET, householdId: households[0]?.id ? String(households[0].id) : '' });
    setAssetModalOpen(true);
  };

  const openEditAsset = (a) => {
    setEditingAssetId(a.id);
    setAssetForm({
      name: a.name || '', category: a.category || 'APPLIANCE', brand: a.brand || '', model: a.model || '',
      serialNumber: a.serialNumber || '', purchaseDate: a.purchaseDate || '',
      purchasePrice: a.purchasePrice != null ? String(a.purchasePrice) : '',
      warrantyExpiryDate: a.warrantyExpiryDate || '', seller: a.seller || '', notes: a.notes || '',
      invoiceDocumentId: a.invoiceDocumentId ? String(a.invoiceDocumentId) : '',
      warrantyDocumentId: a.warrantyDocumentId ? String(a.warrantyDocumentId) : '',
      householdId: a.householdId ? String(a.householdId) : '',
      sharedWithHousehold: Boolean(a.sharedWithHousehold),
      createWarrantyReminder: false, warrantyReminderDaysBefore: 30,
    });
    setAssetModalOpen(true);
  };

  const handleSaveAsset = async (e) => {
    e.preventDefault();
    setSavingAsset(true);
    try {
      const payload = {
        name: assetForm.name.trim(),
        category: assetForm.category,
        brand: assetForm.brand.trim() || null,
        model: assetForm.model.trim() || null,
        serialNumber: assetForm.serialNumber.trim() || null,
        purchaseDate: assetForm.purchaseDate || null,
        purchasePrice: assetForm.purchasePrice ? Number(assetForm.purchasePrice) : null,
        warrantyExpiryDate: assetForm.warrantyExpiryDate || null,
        seller: assetForm.seller.trim() || null,
        notes: assetForm.notes.trim() || null,
        invoiceDocumentId: assetForm.invoiceDocumentId ? Number(assetForm.invoiceDocumentId) : null,
        warrantyDocumentId: assetForm.warrantyDocumentId ? Number(assetForm.warrantyDocumentId) : null,
        householdId: assetForm.householdId ? Number(assetForm.householdId) : null,
        sharedWithHousehold: Boolean(assetForm.householdId && assetForm.sharedWithHousehold),
        createWarrantyReminder: Boolean(assetForm.createWarrantyReminder),
        warrantyReminderDaysBefore: Number(assetForm.warrantyReminderDaysBefore) || 30,
      };
      if (editingAssetId) {
        await api.put(`/household/assets/${editingAssetId}`, payload);
        showNotice('success', 'Asset updated.');
      } else {
        await api.post('/household/assets', payload);
        showNotice('success', 'Household asset saved.');
      }
      setAssetModalOpen(false);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not save asset.');
    } finally {
      setSavingAsset(false);
    }
  };

  const handleDeleteAsset = async (a) => {
    if (!window.confirm(`Delete "${a.name}" and its repair history?`)) return;
    try {
      await api.delete(`/household/assets/${a.id}`);
      showNotice('success', 'Asset deleted.');
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not delete asset.');
    }
  };

  const handleWarrantyReminder = async (a) => {
    try {
      await api.post(`/household/assets/${a.id}/warranty-reminder?daysBefore=30`, {});
      showNotice('success', `Warranty expiry reminder scheduled for "${a.name}".`);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not schedule warranty reminder.');
    }
  };

  const openRepairs = async (a) => {
    setRepairAsset(a);
    try {
      const list = await api.get(`/household/assets/${a.id}/repairs`);
      setAssetRepairs(Array.isArray(list) ? list : []);
    } catch {
      setAssetRepairs([]);
    }
  };

  const handleAddRepair = async (e) => {
    e.preventDefault();
    if (!repairAsset) return;
    setSavingRepair(true);
    try {
      await api.post(`/household/assets/${repairAsset.id}/repairs`, {
        title: repairForm.title.trim(),
        description: repairForm.description.trim() || null,
        serviceDate: repairForm.serviceDate,
        cost: repairForm.cost ? Number(repairForm.cost) : null,
        serviceProvider: repairForm.serviceProvider.trim() || null,
        status: repairForm.status,
        nextServiceDate: repairForm.nextServiceDate || null,
        createNextServiceReminder: Boolean(repairForm.createNextServiceReminder),
      });
      setRepairForm({
        title: '', description: '', serviceDate: new Date().toISOString().slice(0, 10),
        cost: '', serviceProvider: '', status: 'PENDING', nextServiceDate: '', createNextServiceReminder: false,
      });
      await openRepairs(repairAsset);
      await loadAll();
      showNotice('success', 'Repair record added.');
    } catch (err) {
      showNotice('error', err.message || 'Could not record repair.');
    } finally {
      setSavingRepair(false);
    }
  };

  const handleRepairStatus = async (repairId, status) => {
    try {
      await api.patch(`/household/repairs/${repairId}/status`, { status });
      if (repairAsset) await openRepairs(repairAsset);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not update repair status.');
    }
  };

  const openNewItem = () => {
    setEditingItemId(null);
    setItemForm({ ...EMPTY_ITEM, householdId: households[0]?.id ? String(households[0].id) : '' });
    setItemModalOpen(true);
  };

  const openEditItem = (i) => {
    setEditingItemId(i.id);
    setItemForm({
      itemType: i.itemType, title: i.title, description: i.description || '',
      amount: i.amount != null ? String(i.amount) : '', dueDate: i.dueDate || '',
      recurrenceType: i.recurrenceType || 'ONCE', status: i.status || 'PENDING',
      householdId: i.householdId ? String(i.householdId) : '',
      assignedToUserId: i.assignedToUserId ? String(i.assignedToUserId) : '',
      sharedWithHousehold: Boolean(i.sharedWithHousehold),
      createReminder: false,
    });
    setItemModalOpen(true);
  };

  const handleSaveItem = async (e) => {
    e.preventDefault();
    setSavingItem(true);
    try {
      const payload = {
        itemType: itemForm.itemType,
        title: itemForm.title.trim(),
        description: itemForm.description.trim() || null,
        amount: itemForm.amount ? Number(itemForm.amount) : null,
        dueDate: itemForm.dueDate || null,
        recurrenceType: itemForm.recurrenceType,
        status: itemForm.status,
        householdId: itemForm.householdId ? Number(itemForm.householdId) : null,
        assignedToUserId: itemForm.householdId && itemForm.assignedToUserId ? Number(itemForm.assignedToUserId) : null,
        sharedWithHousehold: Boolean(itemForm.householdId && itemForm.sharedWithHousehold),
        createReminder: Boolean(itemForm.createReminder),
      };
      if (editingItemId) {
        await api.put(`/household/items/${editingItemId}`, payload);
        showNotice('success', 'Item updated.');
      } else {
        await api.post('/household/items', payload);
        showNotice('success', 'Household item saved.');
      }
      setItemModalOpen(false);
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not save household item.');
    } finally {
      setSavingItem(false);
    }
  };

  const handleToggleItemDone = async (item) => {
    try {
      const nextStatus = item.status === 'COMPLETED' ? 'PENDING' : 'COMPLETED';
      await api.put(`/household/items/${item.id}`, {
        itemType: item.itemType, title: item.title, description: item.description,
        amount: item.amount, dueDate: item.dueDate, recurrenceType: item.recurrenceType,
        status: nextStatus, householdId: item.householdId, assignedToUserId: item.assignedToUserId,
        sharedWithHousehold: item.sharedWithHousehold, createReminder: false,
      });
      await loadAll();
    } catch (err) {
      showNotice('error', err.message || 'Could not update status.');
    }
  };

  const handleDeleteItem = async (item) => {
    if (!window.confirm(`Delete "${item.title}"?`)) return;
    try {
      await api.delete(`/household/items/${item.id}`);
      await loadAll();
      showNotice('success', 'Household item deleted.');
    } catch (err) {
      showNotice('error', err.message || 'Could not delete item.');
    }
  };

  if (!isAuthenticated) {
    return (
      <div className="space-y-6 animate-fade-in">
        <div className="flex items-start gap-3.5">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-lavender-100 text-brand-700 border border-lavender-200/80">
            <Home className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Household</h1>
            <p className="mt-1 text-sm text-ink-500">Track appliances, warranties, repairs, bills, and shared tasks.</p>
          </div>
        </div>
        <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
          <Lock className="h-8 w-8 text-brand-700 mb-3" />
          <h2 className="text-base font-semibold text-ink-900">Sign in to manage your household</h2>
          <p className="mt-1.5 max-w-sm text-sm text-ink-500">Assets and bills stay private unless you explicitly share them with your family household.</p>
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
            <Home className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-bold tracking-tight text-ink-900">Household</h1>
            <p className="mt-1 text-sm text-ink-500">
              Assets, warranties, repair logs, bills, subscriptions, and assigned responsibilities.
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button type="button" onClick={loadAll} disabled={loading} className="btn-secondary py-2 px-2.5" aria-label="Refresh">
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
          <button type="button" onClick={openNewItem} className="btn-secondary py-2 px-3.5 text-xs sm:text-sm">
            <Receipt className="h-4 w-4" />
            Add Bill / Task
          </button>
          <button type="button" onClick={openNewAsset} className="btn-primary py-2 px-3.5 text-xs sm:text-sm">
            <Plus className="h-4 w-4" />
            Add Asset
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

      {/* Compact Summary Cards */}
      {summary && (
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          <SummaryCard label="Assets & Appliances" value={summary.totalAssets} sub={formatInr(summary.totalAssetValue)} />
          <SummaryCard label="Warranties (45d)" value={summary.warrantyExpiringSoonCount} sub="expiring soon" highlight={summary.warrantyExpiringSoonCount > 0} />
          <SummaryCard label="Pending Repairs" value={summary.pendingRepairCount} sub={`${formatInr(summary.totalRepairSpend)} spent`} />
          <SummaryCard label="Monthly Est. (Bills+Subs)" value={formatInr(Number(summary.recurringBillsMonthlyEstimate || 0) + Number(summary.recurringSubscriptionsMonthlyEstimate || 0))} sub={`${summary.pendingBillCount} bills, ${summary.pendingTaskCount} tasks`} />
        </div>
      )}

      {/* Tabs + Filters */}
      <div className="surface-card p-4 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="inline-flex rounded-xl border border-lavender-200 bg-lavender-50 p-1">
            {[
              ['assets', 'Assets & Warranties'],
              ['items', 'Bills, Subs & Tasks'],
              ['repairs', `Pending Repairs (${pendingRepairs.length})`],
            ].map(([key, label]) => (
              <button
                key={key}
                type="button"
                onClick={() => setTab(key)}
                className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors ${
                  tab === key ? 'bg-white text-brand-800 shadow-soft' : 'text-ink-500 hover:text-ink-800'
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          <Link to="/family" className="inline-flex items-center gap-1.5 text-xs font-semibold text-brand-700 hover:text-brand-900">
            <Users className="h-3.5 w-3.5" />
            Manage Family Sharing
          </Link>
        </div>

        {tab !== 'repairs' && (
          <div className="flex flex-col gap-2.5 md:flex-row md:items-center">
            <div className="relative flex-1">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-400" />
              <input
                type="search"
                value={searchQ}
                onChange={(e) => setSearchQ(e.target.value)}
                placeholder={tab === 'assets' ? 'Search appliances, brand, model, or seller…' : 'Search bills, subscriptions, tasks, or assignee…'}
                className="input-field pl-9 py-2 text-sm"
              />
            </div>
            {tab === 'assets' ? (
              <>
                <select value={catFilter} onChange={(e) => setCatFilter(e.target.value)} className="input-field md:w-44 py-2 text-sm">
                  <option value="">All categories</option>
                  {ASSET_CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
                </select>
                <select value={sortBy} onChange={(e) => setSortBy(e.target.value)} className="input-field md:w-40 py-2 text-sm">
                  <option value="recent">Newest first</option>
                  <option value="warranty">Warranty expiry</option>
                  <option value="price">Highest price</option>
                  <option value="name">Name (A–Z)</option>
                </select>
                <label className="inline-flex items-center gap-1.5 text-xs font-medium text-ink-700 cursor-pointer shrink-0">
                  <input type="checkbox" checked={expiringOnly} onChange={(e) => setExpiringOnly(e.target.checked)} className="rounded border-lavender-300 text-brand-700" />
                  Expiring soon
                </label>
              </>
            ) : (
              <select value={itemTypeFilter} onChange={(e) => setItemTypeFilter(e.target.value)} className="input-field md:w-48 py-2 text-sm">
                <option value="">All types</option>
                {ITEM_TYPES.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
              </select>
            )}
          </div>
        )}
      </div>

      {/* Content */}
      {loading && assets.length === 0 && items.length === 0 ? (
        <LifeLoopLoader label="Loading household records…" />
      ) : tab === 'assets' ? (
        assets.length === 0 ? (
          <EmptyState
            title="No household assets yet"
            text="Add your refrigerator, AC, laptop, bike, or furniture to track purchase invoices, warranties, and repair logs."
            actionLabel="Add Asset"
            onAction={openNewAsset}
          />
        ) : (
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            {assets.map((a) => (
              <article key={a.id} className="surface-card p-5 space-y-3">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <h3 className="text-base font-semibold text-ink-900 truncate">{a.name}</h3>
                      <span className="badge-soft text-[11px]">{a.categoryLabel}</span>
                      {a.sharedWithHousehold && (
                        <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 border border-emerald-200 px-2 py-0.5 text-[10px] font-semibold text-emerald-700">
                          <Users className="h-3 w-3" /> Shared
                        </span>
                      )}
                    </div>
                    <p className="mt-0.5 text-xs text-ink-500">
                      {[a.brand, a.model].filter(Boolean).join(' • ') || 'No brand/model listed'}
                      {!a.ownedByCaller && ` • Owner: ${a.ownerName}`}
                    </p>
                  </div>
                  {a.ownedByCaller && (
                    <div className="flex items-center gap-1 shrink-0">
                      <button type="button" onClick={() => openEditAsset(a)} className="rounded-lg p-1.5 text-ink-400 hover:bg-lavender-100 hover:text-brand-700" aria-label="Edit asset"><Pencil className="h-4 w-4" /></button>
                      <button type="button" onClick={() => handleDeleteAsset(a)} className="rounded-lg p-1.5 text-ink-400 hover:bg-rose-50 hover:text-rose-600" aria-label="Delete asset"><Trash2 className="h-4 w-4" /></button>
                    </div>
                  )}
                </div>

                <div className="grid grid-cols-2 gap-2 text-xs text-ink-600">
                  <div><span className="text-ink-400">Price:</span> <strong>{a.purchasePrice != null ? formatInr(a.purchasePrice) : '—'}</strong></div>
                  <div>
                    <span className="text-ink-400">Warranty:</span>{' '}
                    <strong className={a.warrantyExpired ? 'text-rose-600' : a.warrantyExpiringSoon ? 'text-amber-700' : 'text-ink-800'}>
                      {a.warrantyExpiryDate || '—'}
                    </strong>
                  </div>
                  {a.seller && <div className="col-span-2 truncate"><span className="text-ink-400">Seller:</span> {a.seller}</div>}
                  {a.notes && (
                    <div className="col-span-2 rounded-lg bg-lavender-50/70 border border-lavender-100 px-2.5 py-1.5 text-ink-600 line-clamp-2" title={a.notes}>
                      <span className="text-ink-400 font-medium">Notes:</span> {a.notes}
                    </div>
                  )}
                </div>

                {(a.canOpenInvoiceDocument || a.canOpenWarrantyDocument) && (
                  <div className="flex flex-wrap gap-2 text-[11px]">
                    {a.canOpenInvoiceDocument && (
                      <Link to="/documents" className="inline-flex items-center gap-1 rounded-lg bg-lavender-50 border border-lavender-200 px-2 py-1 text-brand-800 font-medium">
                        <FileText className="h-3 w-3" /> Invoice: {a.invoiceDocumentName}
                      </Link>
                    )}
                    {a.canOpenWarrantyDocument && (
                      <Link to="/documents" className="inline-flex items-center gap-1 rounded-lg bg-lavender-50 border border-lavender-200 px-2 py-1 text-brand-800 font-medium">
                        <ShieldCheck className="h-3 w-3" /> Warranty: {a.warrantyDocumentName}
                      </Link>
                    )}
                  </div>
                )}

                <div className="flex flex-wrap items-center gap-2 border-t border-lavender-100 pt-3">
                  <button type="button" onClick={() => openRepairs(a)} className="btn-secondary py-1.5 px-3 text-xs">
                    <Wrench className="h-3.5 w-3.5" />
                    Repairs ({a.pendingRepairCount} pending)
                  </button>
                  {a.ownedByCaller && a.warrantyExpiryDate && !a.warrantyReminderId && (
                    <button type="button" onClick={() => handleWarrantyReminder(a)} className="btn-ghost py-1.5 px-2.5 text-xs text-brand-700">
                      <BellRing className="h-3.5 w-3.5" />
                      Remind 30d before
                    </button>
                  )}
                  {a.warrantyReminderId && (
                    <span className="inline-flex items-center gap-1 text-[11px] font-medium text-emerald-700">
                      <CalendarClock className="h-3.5 w-3.5" /> Reminder active
                    </span>
                  )}
                </div>
              </article>
            ))}
          </div>
        )
      ) : tab === 'items' ? (
        items.length === 0 ? (
          <EmptyState
            title="No household bills, subscriptions, or tasks yet"
            text="Track recurring electricity/water bills, OTT subscriptions, maintenance, and assigned family chores."
            actionLabel="Add Bill / Task"
            onAction={openNewItem}
          />
        ) : (
          <div className="space-y-2.5">
            {items.map((item) => (
              <div key={item.id} className={`surface-card flex flex-wrap items-center justify-between gap-3 p-4 ${item.status === 'COMPLETED' ? 'opacity-70' : ''}`}>
                <div className="flex items-start gap-3 min-w-0 flex-1">
                  <button
                    type="button"
                    onClick={() => handleToggleItemDone(item)}
                    className={`mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-md border transition-colors ${
                      item.status === 'COMPLETED' ? 'bg-emerald-600 border-emerald-600 text-white' : 'border-lavender-300 bg-white hover:border-brand-600'
                    }`}
                    aria-label="Toggle completed"
                  >
                    {item.status === 'COMPLETED' && <Check className="h-3.5 w-3.5" />}
                  </button>
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <p className={`text-sm font-semibold text-ink-900 ${item.status === 'COMPLETED' ? 'line-through' : ''}`}>{item.title}</p>
                      <span className="badge-soft text-[10px] py-0.5">{item.itemTypeLabel}</span>
                      <span className="text-[10px] font-medium text-ink-500">{item.recurrenceType}</span>
                      {item.sharedWithHousehold && (
                        <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 border border-emerald-200 px-2 py-0.5 text-[10px] font-semibold text-emerald-700">
                          <Users className="h-2.5 w-2.5" /> Shared
                        </span>
                      )}
                    </div>
                    <p className="mt-0.5 text-xs text-ink-500">
                      {item.amount != null ? `${formatInr(item.amount)} • ` : ''}
                      {item.dueDate ? `Due ${item.dueDate} • ` : ''}
                      {item.assignedToName ? `Assigned to ${item.assignedToName}` : 'Unassigned'}
                    </p>
                  </div>
                </div>
                {item.ownedByCaller && (
                  <div className="flex items-center gap-1">
                    <button type="button" onClick={() => openEditItem(item)} className="rounded-lg p-1.5 text-ink-400 hover:bg-lavender-100 hover:text-brand-700" aria-label="Edit item"><Pencil className="h-4 w-4" /></button>
                    <button type="button" onClick={() => handleDeleteItem(item)} className="rounded-lg p-1.5 text-ink-400 hover:bg-rose-50 hover:text-rose-600" aria-label="Delete item"><Trash2 className="h-4 w-4" /></button>
                  </div>
                )}
              </div>
            ))}
          </div>
        )
      ) : (
        pendingRepairs.length === 0 ? (
          <EmptyState title="No pending repairs" text="All household appliances and assets are up to date." />
        ) : (
          <div className="space-y-2.5">
            {pendingRepairs.map((r) => (
              <div key={r.id} className="surface-card flex flex-wrap items-center justify-between gap-3 p-4">
                <div>
                  <p className="text-sm font-semibold text-ink-900">{r.assetName} — {r.title}</p>
                  <p className="text-xs text-ink-500 mt-0.5">
                    {r.serviceDate} • {r.status}{r.cost != null ? ` • ${formatInr(r.cost)}` : ''}{r.serviceProvider ? ` • ${r.serviceProvider}` : ''}
                  </p>
                </div>
                <button type="button" onClick={() => handleRepairStatus(r.id, 'COMPLETED')} className="btn-secondary py-1.5 px-3 text-xs">
                  Mark completed
                </button>
              </div>
            ))}
          </div>
        )
      )}

      {/* Asset Create/Edit Modal */}
      {assetModalOpen && (
        <Modal title={editingAssetId ? 'Edit Household Asset' : 'Add Household Asset'} onClose={() => !savingAsset && setAssetModalOpen(false)}>
          <form onSubmit={handleSaveAsset} className="space-y-3.5">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <Field label="Asset name *">
                <input required value={assetForm.name} onChange={(e) => setAssetForm((p) => ({ ...p, name: e.target.value }))} placeholder="e.g., Samsung Refrigerator" className="input-field" />
              </Field>
              <Field label="Category *">
                <select value={assetForm.category} onChange={(e) => setAssetForm((p) => ({ ...p, category: e.target.value }))} className="input-field">
                  {ASSET_CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
                </select>
              </Field>
              <Field label="Brand">
                <input value={assetForm.brand} onChange={(e) => setAssetForm((p) => ({ ...p, brand: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Model">
                <input value={assetForm.model} onChange={(e) => setAssetForm((p) => ({ ...p, model: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Purchase date">
                <input type="date" value={assetForm.purchaseDate} onChange={(e) => setAssetForm((p) => ({ ...p, purchaseDate: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Purchase price (₹)">
                <input type="number" min="0" step="0.01" value={assetForm.purchasePrice} onChange={(e) => setAssetForm((p) => ({ ...p, purchasePrice: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Warranty expiry date">
                <input type="date" value={assetForm.warrantyExpiryDate} onChange={(e) => setAssetForm((p) => ({ ...p, warrantyExpiryDate: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Seller / Store">
                <input value={assetForm.seller} onChange={(e) => setAssetForm((p) => ({ ...p, seller: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Link invoice (your Documents)">
                <select value={assetForm.invoiceDocumentId} onChange={(e) => setAssetForm((p) => ({ ...p, invoiceDocumentId: e.target.value }))} className="input-field">
                  <option value="">None</option>
                  {documents.map((d) => <option key={d.id} value={d.id}>{d.displayName}</option>)}
                </select>
              </Field>
              <Field label="Link warranty doc (your Documents)">
                <select value={assetForm.warrantyDocumentId} onChange={(e) => setAssetForm((p) => ({ ...p, warrantyDocumentId: e.target.value }))} className="input-field">
                  <option value="">None</option>
                  {documents.map((d) => <option key={d.id} value={d.id}>{d.displayName}</option>)}
                </select>
              </Field>
            </div>
            <Field label="Notes">
              <textarea rows={2} value={assetForm.notes} onChange={(e) => setAssetForm((p) => ({ ...p, notes: e.target.value }))} className="input-field" />
            </Field>
            {households.length > 0 && (
              <div className="rounded-xl border border-lavender-200 bg-lavender-50/50 p-3 space-y-2">
                <Field label="Household (optional)">
                  <select value={assetForm.householdId} onChange={(e) => setAssetForm((p) => ({ ...p, householdId: e.target.value }))} className="input-field py-1.5 text-xs">
                    <option value="">Personal only (do not share)</option>
                    {households.map((h) => <option key={h.id} value={h.id}>{h.name}</option>)}
                  </select>
                </Field>
                {assetForm.householdId && (
                  <label className="flex items-center gap-2 text-xs text-ink-700 cursor-pointer">
                    <input type="checkbox" checked={assetForm.sharedWithHousehold} onChange={(e) => setAssetForm((p) => ({ ...p, sharedWithHousehold: e.target.checked }))} className="rounded border-lavender-300 text-brand-700" />
                    Explicitly share asset details with household members (linked encrypted docs remain private to you).
                  </label>
                )}
              </div>
            )}
            {assetForm.warrantyExpiryDate && !editingAssetId && (
              <label className="flex items-center gap-2 text-xs text-ink-700 cursor-pointer">
                <input type="checkbox" checked={assetForm.createWarrantyReminder} onChange={(e) => setAssetForm((p) => ({ ...p, createWarrantyReminder: e.target.checked }))} className="rounded border-lavender-300 text-brand-700" />
                Schedule warranty expiry reminder 30 days before expiry
              </label>
            )}
            <div className="flex justify-end gap-2 border-t border-lavender-100 pt-3">
              <button type="button" onClick={() => setAssetModalOpen(false)} className="btn-secondary">Cancel</button>
              <button type="submit" disabled={savingAsset} className="btn-primary">{savingAsset ? 'Saving…' : 'Save Asset'}</button>
            </div>
          </form>
        </Modal>
      )}

      {/* Repairs Modal */}
      {repairAsset && (
        <Modal title={`Repairs & Service — ${repairAsset.name}`} onClose={() => setRepairAsset(null)}>
          <div className="space-y-4">
            {repairAsset.ownedByCaller && (
              <form onSubmit={handleAddRepair} className="rounded-xl border border-lavender-200 bg-lavender-50/40 p-3.5 space-y-3">
                <p className="text-xs font-semibold text-ink-900">Log repair or maintenance</p>
                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                  <input required placeholder="e.g., Gas refill / AC servicing" value={repairForm.title} onChange={(e) => setRepairForm((p) => ({ ...p, title: e.target.value }))} className="input-field py-1.5 text-xs" />
                  <input type="date" required value={repairForm.serviceDate} onChange={(e) => setRepairForm((p) => ({ ...p, serviceDate: e.target.value }))} className="input-field py-1.5 text-xs" />
                  <input type="number" min="0" step="0.01" placeholder="Cost (₹)" value={repairForm.cost} onChange={(e) => setRepairForm((p) => ({ ...p, cost: e.target.value }))} className="input-field py-1.5 text-xs" />
                  <input placeholder="Service provider" value={repairForm.serviceProvider} onChange={(e) => setRepairForm((p) => ({ ...p, serviceProvider: e.target.value }))} className="input-field py-1.5 text-xs" />
                  <select value={repairForm.status} onChange={(e) => setRepairForm((p) => ({ ...p, status: e.target.value }))} className="input-field py-1.5 text-xs">
                    {REPAIR_STATUSES.map((s) => <option key={s} value={s}>{s}</option>)}
                  </select>
                  <input type="date" title="Next service date" value={repairForm.nextServiceDate} onChange={(e) => setRepairForm((p) => ({ ...p, nextServiceDate: e.target.value }))} className="input-field py-1.5 text-xs" />
                </div>
                {repairForm.nextServiceDate && (
                  <label className="flex items-center gap-2 text-[11px] text-ink-700 cursor-pointer">
                    <input type="checkbox" checked={repairForm.createNextServiceReminder} onChange={(e) => setRepairForm((p) => ({ ...p, createNextServiceReminder: e.target.checked }))} className="rounded border-lavender-300 text-brand-700" />
                    Also schedule a reminder for next service date ({repairForm.nextServiceDate})
                  </label>
                )}
                <button type="submit" disabled={savingRepair} className="btn-primary py-1.5 px-3 text-xs">
                  {savingRepair ? 'Saving…' : 'Add Repair Record'}
                </button>
              </form>
            )}
            {assetRepairs.length === 0 ? (
              <p className="text-xs text-ink-500 text-center py-4">No repair history logged yet.</p>
            ) : (
              <ul className="space-y-2">
                {assetRepairs.map((r) => (
                  <li key={r.id} className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-lavender-100 bg-white px-3 py-2.5 text-xs">
                    <div>
                      <p className="font-semibold text-ink-900">{r.title}</p>
                      <p className="text-ink-500">{r.serviceDate}{r.cost != null ? ` • ${formatInr(r.cost)}` : ''}{r.serviceProvider ? ` • ${r.serviceProvider}` : ''}</p>
                    </div>
                    {repairAsset.ownedByCaller && (
                      <select value={r.status} onChange={(e) => handleRepairStatus(r.id, e.target.value)} className="input-field py-1 text-[11px] w-32">
                        {REPAIR_STATUSES.map((s) => <option key={s} value={s}>{s}</option>)}
                      </select>
                    )}
                  </li>
                ))}
              </ul>
            )}
          </div>
        </Modal>
      )}

      {/* Bill / Subscription / Task Modal */}
      {itemModalOpen && (
        <Modal title={editingItemId ? 'Edit Household Item' : 'Add Bill, Subscription or Task'} onClose={() => !savingItem && setItemModalOpen(false)}>
          <form onSubmit={handleSaveItem} className="space-y-3.5">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <Field label="Type *">
                <select value={itemForm.itemType} onChange={(e) => setItemForm((p) => ({ ...p, itemType: e.target.value }))} className="input-field">
                  {ITEM_TYPES.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
                </select>
              </Field>
              <Field label="Recurrence">
                <select value={itemForm.recurrenceType} onChange={(e) => setItemForm((p) => ({ ...p, recurrenceType: e.target.value }))} className="input-field">
                  {RECURRENCES.map((r) => <option key={r} value={r}>{r}</option>)}
                </select>
              </Field>
              <Field label="Title *">
                <input required value={itemForm.title} onChange={(e) => setItemForm((p) => ({ ...p, title: e.target.value }))} placeholder="e.g., Electricity Bill" className="input-field" />
              </Field>
              <Field label="Amount (₹)">
                <input type="number" min="0" step="0.01" value={itemForm.amount} onChange={(e) => setItemForm((p) => ({ ...p, amount: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Due date">
                <input type="date" value={itemForm.dueDate} onChange={(e) => setItemForm((p) => ({ ...p, dueDate: e.target.value }))} className="input-field" />
              </Field>
              <Field label="Status">
                <select value={itemForm.status} onChange={(e) => setItemForm((p) => ({ ...p, status: e.target.value }))} className="input-field">
                  <option value="PENDING">PENDING</option>
                  <option value="COMPLETED">COMPLETED</option>
                  <option value="CANCELLED">CANCELLED</option>
                </select>
              </Field>
            </div>
            <Field label="Description">
              <textarea rows={2} value={itemForm.description} onChange={(e) => setItemForm((p) => ({ ...p, description: e.target.value }))} className="input-field" />
            </Field>
            {households.length > 0 && (
              <div className="rounded-xl border border-lavender-200 bg-lavender-50/50 p-3 space-y-2.5">
                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                  <Field label="Household">
                    <select value={itemForm.householdId} onChange={(e) => setItemForm((p) => ({ ...p, householdId: e.target.value, assignedToUserId: '' }))} className="input-field py-1.5 text-xs">
                      <option value="">Personal only</option>
                      {households.map((h) => <option key={h.id} value={h.id}>{h.name}</option>)}
                    </select>
                  </Field>
                  {itemForm.householdId && (
                    <Field label="Assign to member">
                      <select value={itemForm.assignedToUserId} onChange={(e) => setItemForm((p) => ({ ...p, assignedToUserId: e.target.value }))} className="input-field py-1.5 text-xs">
                        <option value="">Unassigned</option>
                        {householdMembers.map((m) => <option key={m.userId} value={m.userId}>{m.fullName} ({m.role})</option>)}
                      </select>
                    </Field>
                  )}
                </div>
                {itemForm.householdId && (
                  <label className="flex items-center gap-2 text-xs text-ink-700 cursor-pointer">
                    <input type="checkbox" checked={itemForm.sharedWithHousehold} onChange={(e) => setItemForm((p) => ({ ...p, sharedWithHousehold: e.target.checked }))} className="rounded border-lavender-300 text-brand-700" />
                    Share with all members of this household
                  </label>
                )}
              </div>
            )}
            {itemForm.dueDate && !editingItemId && (
              <label className="flex items-center gap-2 text-xs text-ink-700 cursor-pointer">
                <input type="checkbox" checked={itemForm.createReminder} onChange={(e) => setItemForm((p) => ({ ...p, createReminder: e.target.checked }))} className="rounded border-lavender-300 text-brand-700" />
                Create linked reminder in Reminders Engine
              </label>
            )}
            <div className="flex justify-end gap-2 border-t border-lavender-100 pt-3">
              <button type="button" onClick={() => setItemModalOpen(false)} className="btn-secondary">Cancel</button>
              <button type="submit" disabled={savingItem} className="btn-primary">{savingItem ? 'Saving…' : 'Save Item'}</button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}

function SummaryCard({ label, value, sub, highlight = false }) {
  return (
    <div className={`surface-card p-4 ${highlight ? 'border-amber-300 bg-amber-50/40' : ''}`}>
      <p className="text-[11px] font-medium text-ink-500">{label}</p>
      <p className="mt-1 text-xl font-bold text-ink-900">{value}</p>
      <p className="mt-0.5 text-[11px] text-ink-500 truncate">{sub}</p>
    </div>
  );
}

function EmptyState({ title, text, actionLabel, onAction }) {
  return (
    <div className="surface-card flex flex-col items-center justify-center p-10 text-center">
      <h3 className="text-sm font-semibold text-ink-900">{title}</h3>
      <p className="mt-1 max-w-md text-xs text-ink-500">{text}</p>
      {actionLabel && onAction && (
        <button type="button" onClick={onAction} className="btn-primary mt-4 py-2 px-4 text-xs">
          <Plus className="h-3.5 w-3.5" /> {actionLabel}
        </button>
      )}
    </div>
  );
}

function Field({ label, children }) {
  return (
    <label className="block space-y-1">
      <span className="text-xs font-medium text-ink-700">{label}</span>
      {children}
    </label>
  );
}

function Modal({ title, onClose, children }) {
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/40 p-4 backdrop-blur-[2px]" role="dialog" aria-modal="true">
      <div className="surface-card w-full max-w-2xl max-h-[90vh] overflow-y-auto p-6 shadow-float animate-fade-in">
        <div className="flex items-center justify-between border-b border-lavender-100 pb-3 mb-4">
          <h2 className="text-base font-bold text-ink-900">{title}</h2>
          <button type="button" onClick={onClose} className="rounded-lg p-1.5 text-ink-500 hover:bg-lavender-100" aria-label="Close">
            <X className="h-5 w-5" />
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}
