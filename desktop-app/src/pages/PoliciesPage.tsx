import {
  AlertTriangle,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Clock,
  Info,
  Loader2,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  ShieldBan,
  ShieldCheck,
  Trash2,
  Tv,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { PolicyFormModal } from '../components/PolicyFormModal';
import { EmptyState, ErrorState, LoadingState } from '../components/StateFeedback';
import { useLinkedDevices } from '../hooks/useLinkedDevices';
import { ApiClientError, getErrorMessage, isRequestCanceled } from '../services/apiClient';
import { monitoringService } from '../services/monitoringService';
import { policyService } from '../services/policyService';
import type { ApplicationResponse, PolicyResponse, PolicyType } from '../types/api';
import { formatDateTime } from '../utils/formatters';
import {
  formatMinutesAsLabel,
  getPolicyTypeLabel,
  MAX_ACTIVE_POLICIES_PER_DEVICE,
  POLICY_SYNC_SAVED_MESSAGE,
} from '../utils/policies';

type PolicyTypeFilter = 'ALL' | PolicyType;
type PolicyStatusFilter = 'ALL' | 'ENABLED' | 'DISABLED';

const PAGE_SIZE = 25;

export function PoliciesPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const {
    devices,
    loading: devicesLoading,
    error: devicesError,
    selectedDeviceId,
    setSelectedDeviceId,
    reloadDevices,
  } = useLinkedDevices();

  const [searchQuery, setSearchQuery] = useState('');
  const [typeFilter, setTypeFilter] = useState<PolicyTypeFilter>('ALL');
  const [statusFilter, setStatusFilter] = useState<PolicyStatusFilter>('ALL');

  // Server pagination state (used when no client filters are active)
  const [serverPage, setServerPage] = useState(0);
  const [serverItems, setServerItems] = useState<PolicyResponse[]>([]);
  const [serverHasNext, setServerHasNext] = useState(false);

  // Full dataset state (used when filtering/searching or validating duplicates in modal)
  const [allPolicies, setAllPolicies] = useState<PolicyResponse[]>([]);
  const [fullTruncated, setFullTruncated] = useState(false);
  const [clientPage, setClientPage] = useState(0);
  const [policyRevision, setPolicyRevision] = useState<number | null>(null);

  // Device inventory (for app names and policy creation picker)
  const [applications, setApplications] = useState<ApplicationResponse[]>([]);
  const [appsLoading, setAppsLoading] = useState(false);
  const [appsError, setAppsError] = useState<string | null>(null);
  const [appsTruncated, setAppsTruncated] = useState(false);

  // Loading & feedback
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [bannerSuccess, setBannerSuccess] = useState<string | null>(null);
  const [bannerError, setBannerError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);
  const [appsReloadNonce, setAppsReloadNonce] = useState(0);

  // Modal & mutations
  const [modalOpen, setModalOpen] = useState(false);
  const [modalMode, setModalMode] = useState<'create' | 'edit'>('create');
  const [editingPolicy, setEditingPolicy] = useState<PolicyResponse | null>(null);
  const [initialPackageName, setInitialPackageName] = useState<string | null>(null);

  const [togglingPolicyId, setTogglingPolicyId] = useState<number | null>(null);
  const [deletingPolicy, setDeletingPolicy] = useState<PolicyResponse | null>(null);
  const [deleteSubmitting, setDeleteSubmitting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const policyRequestIdRef = useRef(0);
  const appsRequestIdRef = useRef(0);
  const handledCreatePackageRef = useRef<string | null>(null);

  const selectedDevice = useMemo(
    () => devices.find((d) => d.id === selectedDeviceId) ?? null,
    [devices, selectedDeviceId],
  );

  const isClientFilterActive =
    searchQuery.trim() !== '' || typeFilter !== 'ALL' || statusFilter !== 'ALL';

  const appNameMap = useMemo(() => {
    const map = new Map<string, string>();
    for (const app of applications) {
      if (app.appName && app.appName.trim() !== '') {
        map.set(app.packageName, app.appName);
      }
    }
    return map;
  }, [applications]);

  const getAppDisplayName = useCallback(
    (packageName: string) => appNameMap.get(packageName) ?? packageName,
    [appNameMap],
  );

  const resetForDeviceSwitch = useCallback(
    (nextDeviceId: number) => {
      setServerItems([]);
      setAllPolicies([]);
      setServerHasNext(false);
      setFullTruncated(false);
      setPolicyRevision(null);
      setServerPage(0);
      setClientPage(0);
      setApplications([]);
      setAppsError(null);
      setAppsTruncated(false);
      setError(null);
      setBannerSuccess(null);
      setBannerError(null);
      setModalOpen(false);
      setEditingPolicy(null);
      setInitialPackageName(null);
      setDeletingPolicy(null);
      setDeleteError(null);
      setSelectedDeviceId(nextDeviceId);
    },
    [setSelectedDeviceId],
  );

  // Load policies
  useEffect(() => {
    if (selectedDeviceId === null) {
      return;
    }

    const controller = new AbortController();
    const currentRequestId = ++policyRequestIdRef.current;

    const run = async () => {
      setLoading(true);
      setError(null);

      try {
        if (isClientFilterActive || modalOpen) {
          const result = await policyService.getAllPolicies(selectedDeviceId, controller.signal);
          if (policyRequestIdRef.current !== currentRequestId) {
            return;
          }
          setAllPolicies(result.items);
          setFullTruncated(result.truncated);
          setPolicyRevision(result.policyRevision);
          setServerItems([]);
        } else {
          const pageData = await policyService.listPolicies(
            selectedDeviceId,
            { page: serverPage, size: PAGE_SIZE },
            controller.signal,
          );
          if (policyRequestIdRef.current !== currentRequestId) {
            return;
          }
          setServerItems(pageData.items);
          setServerHasNext(pageData.hasNext);
          setPolicyRevision(pageData.policyRevision);
          setFullTruncated(false);
        }
      } catch (err) {
        if (policyRequestIdRef.current !== currentRequestId || isRequestCanceled(err)) {
          return;
        }
        setServerItems([]);
        setAllPolicies([]);
        setError(getErrorMessage(err));
      } finally {
        if (policyRequestIdRef.current === currentRequestId) {
          setLoading(false);
        }
      }
    };

    void run();

    return () => {
      controller.abort();
    };
  }, [isClientFilterActive, modalOpen, reloadNonce, selectedDeviceId, serverPage]);

  // Load device inventory (including absent apps so historical policy app names can resolve if present before)
  useEffect(() => {
    if (selectedDeviceId === null) {
      return;
    }

    const controller = new AbortController();
    const currentRequestId = ++appsRequestIdRef.current;

    const run = async () => {
      setAppsLoading(true);
      setAppsError(null);

      try {
        const result = await monitoringService.getAllApplications(
          selectedDeviceId,
          true,
          controller.signal,
        );
        if (appsRequestIdRef.current !== currentRequestId) {
          return;
        }
        setApplications(result.items);
        setAppsTruncated(result.truncated);
      } catch (err) {
        if (appsRequestIdRef.current !== currentRequestId || isRequestCanceled(err)) {
          return;
        }
        setApplications([]);
        setAppsError(getErrorMessage(err));
      } finally {
        if (appsRequestIdRef.current === currentRequestId) {
          setAppsLoading(false);
        }
      }
    };

    void run();

    return () => {
      controller.abort();
    };
  }, [appsReloadNonce, selectedDeviceId]);

  // Support pre-selecting a package via ?createPackage=... from Applications page
  useEffect(() => {
    const requestedPkg = searchParams.get('createPackage');
    if (!requestedPkg || selectedDeviceId === null || devicesLoading) {
      return;
    }
    if (handledCreatePackageRef.current === requestedPkg) {
      return;
    }
    handledCreatePackageRef.current = requestedPkg;
    setModalMode('create');
    setEditingPolicy(null);
    setInitialPackageName(requestedPkg);
    setModalOpen(true);

    const next = new URLSearchParams(searchParams);
    next.delete('createPackage');
    setSearchParams(next, { replace: true });
  }, [devicesLoading, searchParams, selectedDeviceId, setSearchParams]);

  const filteredItems = useMemo(() => {
    if (!isClientFilterActive) {
      return serverItems;
    }
    const query = searchQuery.trim().toLowerCase();
    return allPolicies.filter((policy) => {
      if (typeFilter !== 'ALL' && policy.policyType !== typeFilter) {
        return false;
      }
      if (statusFilter === 'ENABLED' && !policy.enabled) {
        return false;
      }
      if (statusFilter === 'DISABLED' && policy.enabled) {
        return false;
      }
      if (!query) {
        return true;
      }
      const pkgMatch = policy.packageName.toLowerCase().includes(query);
      const appName = (appNameMap.get(policy.packageName) ?? '').toLowerCase();
      return pkgMatch || appName.includes(query);
    });
  }, [allPolicies, appNameMap, isClientFilterActive, searchQuery, serverItems, statusFilter, typeFilter]);

  const totalFilteredCount = filteredItems.length;
  const totalClientPages = Math.max(1, Math.ceil(totalFilteredCount / PAGE_SIZE));
  const safeClientPage = Math.min(clientPage, totalClientPages - 1);

  const visibleItems = useMemo(() => {
    if (!isClientFilterActive) {
      return serverItems;
    }
    const start = safeClientPage * PAGE_SIZE;
    return filteredItems.slice(start, start + PAGE_SIZE);
  }, [filteredItems, isClientFilterActive, safeClientPage, serverItems]);

  const currentPage = isClientFilterActive ? safeClientPage : serverPage;
  const hasPrevious = currentPage > 0;
  const hasNext = isClientFilterActive ? safeClientPage + 1 < totalClientPages : serverHasNext;

  const handleRefresh = () => {
    setBannerError(null);
    setReloadNonce((n) => n + 1);
    setAppsReloadNonce((n) => n + 1);
  };

  const handleOpenCreate = () => {
    setBannerSuccess(null);
    setBannerError(null);
    setModalMode('create');
    setEditingPolicy(null);
    setInitialPackageName(null);
    setModalOpen(true);
  };

  const handleOpenEdit = (policy: PolicyResponse) => {
    setBannerSuccess(null);
    setBannerError(null);
    setModalMode('edit');
    setEditingPolicy(policy);
    setInitialPackageName(null);
    setModalOpen(true);
  };

  const handleModalSaved = (policy: PolicyResponse, action: 'create' | 'edit') => {
    setModalOpen(false);
    setEditingPolicy(null);
    setInitialPackageName(null);
    setPolicyRevision(policy.policyRevision);
    setBannerError(null);
    const appLabel = getAppDisplayName(policy.packageName);
    setBannerSuccess(
      `${action === 'create' ? 'Đã tạo' : 'Đã cập nhật'} chính sách cho ${appLabel}. ${POLICY_SYNC_SAVED_MESSAGE}`,
    );
    setReloadNonce((n) => n + 1);
  };

  const handleConflictReload = (latestPolicy: PolicyResponse | null) => {
    if (latestPolicy) {
      setEditingPolicy(latestPolicy);
      setPolicyRevision(latestPolicy.policyRevision);
    }
    setReloadNonce((n) => n + 1);
  };

  const handleToggleEnabled = async (policy: PolicyResponse) => {
    if (selectedDeviceId === null || togglingPolicyId !== null || deleteSubmitting) {
      return;
    }

    setTogglingPolicyId(policy.id);
    setBannerSuccess(null);
    setBannerError(null);

    try {
      const updated = await policyService.updatePolicy(selectedDeviceId, policy.id, {
        policyType: policy.policyType,
        dailyLimitMinutes: policy.policyType === 'DAILY_TIME_LIMIT' ? policy.dailyLimitMinutes : null,
        enabled: !policy.enabled,
        expectedVersion: policy.version,
      });
      setPolicyRevision(updated.policyRevision);
      const appLabel = getAppDisplayName(policy.packageName);
      setBannerSuccess(
        `Đã ${updated.enabled ? 'bật' : 'tắt'} chính sách cho ${appLabel}. ${POLICY_SYNC_SAVED_MESSAGE}`,
      );
      setReloadNonce((n) => n + 1);
    } catch (err) {
      setBannerError(getErrorMessage(err));
      if (err instanceof ApiClientError && (err.status === 409 || err.status === 404)) {
        setReloadNonce((n) => n + 1);
      }
    } finally {
      setTogglingPolicyId(null);
    }
  };

  const handleConfirmDelete = async () => {
    if (selectedDeviceId === null || !deletingPolicy || deleteSubmitting) {
      return;
    }

    setDeleteSubmitting(true);
    setDeleteError(null);
    setBannerSuccess(null);
    setBannerError(null);

    try {
      await policyService.deletePolicy(selectedDeviceId, deletingPolicy.id, deletingPolicy.version);
      const appLabel = getAppDisplayName(deletingPolicy.packageName);
      setDeletingPolicy(null);
      setBannerSuccess(
        `Đã xóa chính sách trên máy chủ cho ${appLabel}. ${POLICY_SYNC_SAVED_MESSAGE}`,
      );
      setReloadNonce((n) => n + 1);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409) {
        setDeletingPolicy(null);
        setBannerError(getErrorMessage(err));
        setReloadNonce((n) => n + 1);
        return;
      }
      setDeleteError(getErrorMessage(err));
      if (err instanceof ApiClientError && err.status === 404) {
        setReloadNonce((n) => n + 1);
      }
    } finally {
      setDeleteSubmitting(false);
    }
  };

  const existingPoliciesForModal = allPolicies.length > 0 ? allPolicies : serverItems;

  if (devicesLoading) {
    return <LoadingState message="Đang tải danh sách thiết bị..." />;
  }

  if (devicesError) {
    return <ErrorState message={devicesError} onRetry={() => void reloadDevices()} />;
  }

  if (devices.length === 0) {
    return (
      <EmptyState
        title="Chưa có Android TV nào được liên kết"
        description="Vui lòng ghép nối ít nhất một Android TV trong mục Thiết bị để quản lý chính sách sử dụng ứng dụng."
        icon={<Tv className="h-6 w-6" />}
        action={
          <Link
            to="/devices"
            className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700"
          >
            Đi tới Quản lý thiết bị
          </Link>
        }
      />
    );
  }

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div>
          <div className="flex flex-wrap items-center gap-2.5">
            <h2 className="text-xl font-bold text-slate-900 dark:text-white">
              Quản lý chính sách
            </h2>
            {policyRevision !== null ? (
              <span
                title="Phiên bản chính sách hiện tại của thiết bị trên máy chủ"
                className="inline-flex items-center rounded-full bg-indigo-50 px-2.5 py-0.5 font-mono text-xs font-medium text-indigo-700 dark:bg-indigo-950/60 dark:text-indigo-300"
              >
                Phiên bản máy chủ: #{policyRevision}
              </span>
            ) : null}
          </div>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Thiết lập giới hạn thời gian hằng ngày hoặc hạn chế ứng dụng trên máy chủ cho từng
            Android TV.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={handleRefresh}
            disabled={loading || togglingPolicyId !== null || deleteSubmitting}
            className="inline-flex items-center justify-center gap-2 rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-xs transition hover:bg-slate-50 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            Làm mới
          </button>
          <button
            type="button"
            onClick={handleOpenCreate}
            disabled={selectedDeviceId === null || togglingPolicyId !== null || deleteSubmitting}
            className="inline-flex items-center justify-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white shadow-xs transition hover:bg-indigo-700 disabled:opacity-60"
          >
            <Plus className="h-4 w-4" />
            Tạo chính sách
          </button>
        </div>
      </div>

      {/* Feedback banners */}
      {bannerSuccess ? (
        <div className="flex items-start justify-between gap-3 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800 dark:border-emerald-900/60 dark:bg-emerald-950/40 dark:text-emerald-200">
          <div className="flex items-start gap-2.5">
            <CheckCircle2 className="mt-0.5 h-4.5 w-4.5 shrink-0 text-emerald-600 dark:text-emerald-400" />
            <span>{bannerSuccess}</span>
          </div>
          <button
            type="button"
            onClick={() => setBannerSuccess(null)}
            aria-label="Đóng thông báo"
            className="rounded p-0.5 text-emerald-700/70 hover:bg-emerald-100 hover:text-emerald-900 dark:text-emerald-300 dark:hover:bg-emerald-900/40"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      ) : null}

      {bannerError ? (
        <div className="flex items-start justify-between gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300">
          <div className="flex items-start gap-2.5">
            <AlertTriangle className="mt-0.5 h-4.5 w-4.5 shrink-0" />
            <span>{bannerError}</span>
          </div>
          <button
            type="button"
            onClick={() => setBannerError(null)}
            aria-label="Đóng thông báo lỗi"
            className="rounded p-0.5 text-rose-700/70 hover:bg-rose-100 hover:text-rose-900 dark:text-rose-300 dark:hover:bg-rose-900/40"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      ) : null}

      {/* Filters bar */}
      <div className="rounded-xl border border-slate-200 bg-white p-4 shadow-xs dark:border-slate-800 dark:bg-slate-900">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-12">
          <div className="md:col-span-3">
            <label
              htmlFor="policies-device-select"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Chọn Android TV
            </label>
            <select
              id="policies-device-select"
              value={selectedDeviceId ?? ''}
              onChange={(e) => resetForDeviceSwitch(Number(e.target.value))}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
            >
              {devices.map((device) => (
                <option key={device.id} value={device.id}>
                  {device.deviceName} (#{device.id})
                </option>
              ))}
            </select>
          </div>

          <div className="md:col-span-4">
            <label
              htmlFor="policies-search"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Tìm theo tên ứng dụng hoặc package name
            </label>
            <div className="relative mt-1.5">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
              <input
                id="policies-search"
                type="text"
                value={searchQuery}
                onChange={(e) => {
                  setSearchQuery(e.target.value);
                  setClientPage(0);
                }}
                placeholder="Ví dụ: YouTube hoặc com.google..."
                className="block w-full rounded-lg border border-slate-300 bg-white py-2 pl-9 pr-3 text-sm text-slate-900 placeholder-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white dark:placeholder-slate-500"
              />
            </div>
          </div>

          <div className="md:col-span-3">
            <label
              htmlFor="policies-type-filter"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Loại chính sách
            </label>
            <select
              id="policies-type-filter"
              value={typeFilter}
              onChange={(e) => {
                setTypeFilter(e.target.value as PolicyTypeFilter);
                setClientPage(0);
              }}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
            >
              <option value="ALL">Tất cả loại</option>
              <option value="DAILY_TIME_LIMIT">Giới hạn thời gian hằng ngày</option>
              <option value="ALWAYS_RESTRICTED">Luôn hạn chế</option>
            </select>
          </div>

          <div className="md:col-span-2">
            <label
              htmlFor="policies-status-filter"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Trạng thái
            </label>
            <select
              id="policies-status-filter"
              value={statusFilter}
              onChange={(e) => {
                setStatusFilter(e.target.value as PolicyStatusFilter);
                setClientPage(0);
              }}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
            >
              <option value="ALL">Tất cả</option>
              <option value="ENABLED">Đang bật</option>
              <option value="DISABLED">Đang tắt</option>
            </select>
          </div>
        </div>

        <div className="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 pt-3 text-xs text-slate-500 dark:border-slate-800 dark:text-slate-400">
          <span>
            Giới hạn tối đa {MAX_ACTIVE_POLICIES_PER_DEVICE} chính sách đang hoạt động mỗi thiết bị.
          </span>
          {isClientFilterActive && !loading && !error ? (
            <span>
              Tìm thấy{' '}
              <strong className="text-slate-800 dark:text-slate-200">{totalFilteredCount}</strong> /{' '}
              {allPolicies.length} chính sách
              {fullTruncated ? ' (đã đạt giới hạn tải tối đa)' : ''}
            </span>
          ) : null}
        </div>
      </div>

      {/* Main Content */}
      {loading ? (
        <LoadingState message="Đang tải danh sách chính sách..." />
      ) : error ? (
        <ErrorState
          message={error}
          onRetry={() => {
            void reloadDevices();
            handleRefresh();
          }}
        />
      ) : visibleItems.length === 0 ? (
        <EmptyState
          title={
            isClientFilterActive
              ? 'Không tìm thấy chính sách phù hợp'
              : 'Chưa có chính sách nào trên máy chủ'
          }
          description={
            isClientFilterActive
              ? 'Không có chính sách nào khớp với từ khóa tìm kiếm hoặc bộ lọc hiện tại.'
              : 'Tạo chính sách đầu tiên để giới hạn thời gian sử dụng hoặc hạn chế ứng dụng trên Android TV này.'
          }
          icon={<ShieldCheck className="h-6 w-6" />}
          action={
            isClientFilterActive ? (
              <button
                type="button"
                onClick={() => {
                  setSearchQuery('');
                  setTypeFilter('ALL');
                  setStatusFilter('ALL');
                  setClientPage(0);
                }}
                className="rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
              >
                Xóa bộ lọc
              </button>
            ) : (
              <button
                type="button"
                onClick={handleOpenCreate}
                className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700"
              >
                <Plus className="h-4 w-4" />
                Tạo chính sách đầu tiên
              </button>
            )
          }
        />
      ) : (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xs dark:border-slate-800 dark:bg-slate-900">
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm dark:divide-slate-800">
              <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:bg-slate-950/60 dark:text-slate-400">
                <tr>
                  <th scope="col" className="px-5 py-3.5">
                    Ứng dụng
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Loại chính sách
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Giới hạn thời gian
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Trạng thái
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Phiên bản
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Tạo / Cập nhật
                  </th>
                  <th scope="col" className="px-5 py-3.5 text-right">
                    Thao tác
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                {visibleItems.map((policy) => {
                  const displayName = getAppDisplayName(policy.packageName);
                  const isDailyLimit = policy.policyType === 'DAILY_TIME_LIMIT';
                  const isToggling = togglingPolicyId === policy.id;
                  const rowBusy = isToggling || togglingPolicyId !== null || deleteSubmitting;

                  return (
                    <tr
                      key={policy.id}
                      className="transition hover:bg-slate-50/70 dark:hover:bg-slate-800/40"
                    >
                      <td className="px-5 py-4">
                        <div className="font-semibold text-slate-900 dark:text-white">
                          {displayName}
                        </div>
                        <div className="mt-0.5 break-all font-mono text-xs text-slate-500 dark:text-slate-400">
                          {policy.packageName}
                        </div>
                      </td>

                      <td className="px-5 py-4">
                        <span
                          className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ${
                            isDailyLimit
                              ? 'bg-indigo-50 text-indigo-700 dark:bg-indigo-950/60 dark:text-indigo-300'
                              : 'bg-rose-50 text-rose-700 dark:bg-rose-950/60 dark:text-rose-300'
                          }`}
                        >
                          {isDailyLimit ? (
                            <Clock className="h-3.5 w-3.5" />
                          ) : (
                            <ShieldBan className="h-3.5 w-3.5" />
                          )}
                          {getPolicyTypeLabel(policy.policyType)}
                        </span>
                      </td>

                      <td className="px-5 py-4 text-xs font-medium text-slate-800 dark:text-slate-200">
                        {isDailyLimit
                          ? formatMinutesAsLabel(policy.dailyLimitMinutes)
                          : 'Không áp dụng'}
                      </td>

                      <td className="px-5 py-4">
                        <div className="flex items-center gap-2.5">
                          <button
                            type="button"
                            role="switch"
                            aria-checked={policy.enabled}
                            aria-label={`${policy.enabled ? 'Tắt' : 'Bật'} chính sách cho ${displayName}`}
                            disabled={rowBusy}
                            onClick={() => void handleToggleEnabled(policy)}
                            className={`relative inline-flex h-5 w-9 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-1 disabled:cursor-not-allowed disabled:opacity-50 dark:focus:ring-offset-slate-900 ${
                              policy.enabled ? 'bg-emerald-600' : 'bg-slate-300 dark:bg-slate-700'
                            }`}
                          >
                            <span
                              className={`pointer-events-none inline-block h-4 w-4 transform rounded-full bg-white shadow transition ${
                                policy.enabled ? 'translate-x-4' : 'translate-x-0'
                              }`}
                            />
                          </button>
                          <span
                            className={`inline-flex items-center gap-1 text-xs font-medium ${
                              policy.enabled
                                ? 'text-emerald-700 dark:text-emerald-400'
                                : 'text-slate-500 dark:text-slate-400'
                            }`}
                          >
                            {isToggling ? (
                              <Loader2 className="h-3.5 w-3.5 animate-spin" />
                            ) : null}
                            {policy.enabled ? 'Đang bật' : 'Đang tắt'}
                          </span>
                        </div>
                      </td>

                      <td className="px-5 py-4">
                        <span className="inline-flex rounded-md bg-slate-100 px-2 py-0.5 font-mono text-xs font-medium text-slate-700 dark:bg-slate-800 dark:text-slate-300">
                          v{policy.version}
                        </span>
                      </td>

                      <td className="px-5 py-4 text-xs text-slate-600 dark:text-slate-300">
                        <div>Tạo: {formatDateTime(policy.createdAt)}</div>
                        <div className="mt-0.5 text-slate-500 dark:text-slate-400">
                          Sửa: {formatDateTime(policy.updatedAt)}
                        </div>
                      </td>

                      <td className="px-5 py-4 text-right">
                        <div className="inline-flex items-center justify-end gap-1.5">
                          <button
                            type="button"
                            onClick={() => handleOpenEdit(policy)}
                            disabled={rowBusy}
                            aria-label={`Chỉnh sửa chính sách ${displayName}`}
                            className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
                          >
                            <Pencil className="h-3.5 w-3.5" />
                            Sửa
                          </button>
                          <button
                            type="button"
                            onClick={() => {
                              setDeleteError(null);
                              setDeletingPolicy(policy);
                            }}
                            disabled={rowBusy}
                            aria-label={`Xóa chính sách ${displayName}`}
                            className="inline-flex items-center gap-1 rounded-lg border border-rose-200 bg-white px-2.5 py-1.5 text-xs font-medium text-rose-600 transition hover:bg-rose-50 disabled:opacity-50 dark:border-rose-900/60 dark:bg-slate-800 dark:text-rose-400 dark:hover:bg-rose-950/40"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                            Xóa
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          {/* Pagination footer */}
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-200 bg-slate-50/70 px-5 py-3 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-950/40 dark:text-slate-400">
            <span>
              Trang <strong className="text-slate-900 dark:text-white">{currentPage + 1}</strong>
              {isClientFilterActive ? ` / ${totalClientPages}` : ''}
              {' · '}
              {visibleItems.length} chính sách trên trang này
            </span>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() =>
                  isClientFilterActive
                    ? setClientPage((p) => Math.max(0, p - 1))
                    : setServerPage((p) => Math.max(0, p - 1))
                }
                disabled={!hasPrevious || loading}
                className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
              >
                <ChevronLeft className="h-4 w-4" />
                Trước
              </button>
              <button
                type="button"
                onClick={() =>
                  isClientFilterActive
                    ? setClientPage((p) => p + 1)
                    : setServerPage((p) => p + 1)
                }
                disabled={!hasNext || loading}
                className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
              >
                Sau
                <ChevronRight className="h-4 w-4" />
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Synchronization notes */}
      <div className="rounded-xl border border-slate-200 bg-white p-4 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300">
        <div className="flex items-start gap-2.5">
          <Info className="mt-0.5 h-4 w-4 shrink-0 text-indigo-600 dark:text-indigo-400" />
          <div className="space-y-1.5">
            <p className="font-semibold text-slate-800 dark:text-slate-100">
              Lưu ý về đồng bộ và thực thi chính sách
            </p>
            <ul className="list-disc space-y-1 pl-4 text-slate-600 dark:text-slate-400">
              <li>
                Desktop chỉ quản lý chính sách trên máy chủ. Android TV Agent sẽ nhận thay
                đổi trong lần đồng bộ tiếp theo — mốc <code className="font-mono text-[11px]">lastSeenAt</code> không
                xác nhận Agent đã áp dụng phiên bản chính sách mới nhất.
              </li>
              <li>TV, Web, Mobile và Desktop dùng chung một chính sách cho mỗi ứng dụng sau khi ghép nối.</li>
              <li>
                Sau khi TV đồng bộ thành công, tải lại danh sách để xem thay đổi từ TV. Nếu có xung đột, hãy xác nhận phiên bản trên TV.
              </li>
              <li>Việc thực thi phụ thuộc vào trạng thái Agent và các quyền Android cần thiết.</li>
              <li>
                Chính sách không đảm bảo ngăn người dùng tắt quyền hoặc gỡ cài đặt Agent.
              </li>
            </ul>
          </div>
        </div>
      </div>

      {/* Create / Edit Modal */}
      {selectedDeviceId !== null ? (
        <PolicyFormModal
          open={modalOpen}
          mode={modalMode}
          deviceId={selectedDeviceId}
          deviceName={selectedDevice?.deviceName ?? `Thiết bị #${selectedDeviceId}`}
          applications={applications}
          applicationsLoading={appsLoading}
          applicationsError={appsError}
          applicationsTruncated={appsTruncated}
          existingPolicies={existingPoliciesForModal}
          editingPolicy={editingPolicy}
          initialPackageName={initialPackageName}
          onClose={() => {
            setModalOpen(false);
            setEditingPolicy(null);
            setInitialPackageName(null);
          }}
          onSaved={handleModalSaved}
          onConflictReload={handleConflictReload}
          onRetryLoadApps={() => setAppsReloadNonce((n) => n + 1)}
        />
      ) : null}

      {/* Delete Confirmation Dialog */}
      <ConfirmDialog
        open={deletingPolicy !== null}
        title="Xóa chính sách trên máy chủ"
        description={
          deletingPolicy
            ? `Bạn có chắc chắn muốn xóa chính sách cho ứng dụng "${getAppDisplayName(deletingPolicy.packageName)}" (${deletingPolicy.packageName}) trên thiết bị "${selectedDevice?.deviceName ?? `#${selectedDeviceId}`}"? TV sẽ nhận yêu cầu xóa trong lần đồng bộ thành công tiếp theo. Khi ngoại tuyến, TV vẫn có thể áp dụng chính sách đã lưu.`
            : ''
        }
        confirmLabel="Xóa chính sách"
        cancelLabel="Hủy"
        isLoading={deleteSubmitting}
        errorMessage={deleteError}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          if (!deleteSubmitting) {
            setDeletingPolicy(null);
            setDeleteError(null);
          }
        }}
      />
    </div>
  );
}
