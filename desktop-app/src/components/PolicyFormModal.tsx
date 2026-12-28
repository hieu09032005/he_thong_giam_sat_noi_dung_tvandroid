import {
  AlertTriangle,
  Clock,
  Loader2,
  RefreshCw,
  Search,
  ShieldBan,
  ShieldCheck,
  X,
} from 'lucide-react';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { ApiClientError, getErrorMessage } from '../services/apiClient';
import { policyService } from '../services/policyService';
import type { ApplicationResponse, PolicyResponse, PolicyType } from '../types/api';
import {
  isProtectedPackage,
  MAX_DAILY_LIMIT_MINUTES,
  MIN_DAILY_LIMIT_MINUTES,
  QUICK_DAILY_LIMIT_PRESETS,
  validateDailyLimitInput,
} from '../utils/policies';

interface PolicyFormModalProps {
  open: boolean;
  mode: 'create' | 'edit';
  deviceId: number;
  deviceName: string;
  applications: ApplicationResponse[];
  applicationsLoading: boolean;
  applicationsError: string | null;
  applicationsTruncated?: boolean;
  existingPolicies: PolicyResponse[];
  editingPolicy?: PolicyResponse | null;
  initialPackageName?: string | null;
  onClose: () => void;
  onSaved: (policy: PolicyResponse, action: 'create' | 'edit') => void;
  onConflictReload: (latestPolicy: PolicyResponse | null) => void;
  onRetryLoadApps?: () => void;
}

export function PolicyFormModal(props: PolicyFormModalProps) {
  if (!props.open) {
    return null;
  }

  const dialogKey =
    props.mode === 'edit' && props.editingPolicy
      ? `edit-${props.deviceId}-${props.editingPolicy.id}`
      : `create-${props.deviceId}-${props.initialPackageName ?? ''}`;

  return <PolicyFormDialog key={dialogKey} {...props} />;
}

function PolicyFormDialog({
  mode,
  deviceId,
  deviceName,
  applications,
  applicationsLoading,
  applicationsError,
  applicationsTruncated = false,
  existingPolicies,
  editingPolicy = null,
  initialPackageName = null,
  onClose,
  onSaved,
  onConflictReload,
  onRetryLoadApps,
}: PolicyFormModalProps) {
  const [appSearch, setAppSearch] = useState('');
  const [selectedPackage, setSelectedPackage] = useState<string>(() => {
    if (mode === 'edit' && editingPolicy) {
      return editingPolicy.packageName;
    }
    return initialPackageName ?? '';
  });
  const [policyType, setPolicyType] = useState<PolicyType>(() =>
    mode === 'edit' && editingPolicy ? editingPolicy.policyType : 'DAILY_TIME_LIMIT',
  );
  const [dailyLimitInput, setDailyLimitInput] = useState<string>(() =>
    mode === 'edit' && editingPolicy && editingPolicy.dailyLimitMinutes !== null
      ? String(editingPolicy.dailyLimitMinutes)
      : '60',
  );
  const [enabled, setEnabled] = useState<boolean>(() =>
    mode === 'edit' && editingPolicy ? editingPolicy.enabled : true,
  );
  const [expectedVersion, setExpectedVersion] = useState<number>(() =>
    mode === 'edit' && editingPolicy ? editingPolicy.version : 0,
  );

  const [submitting, setSubmitting] = useState(false);
  const [refreshingConflict, setRefreshingConflict] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [validationError, setValidationError] = useState<string | null>(null);

  const activePolicyPackages = useMemo(
    () => new Set(existingPolicies.map((p) => p.packageName)),
    [existingPolicies],
  );

  const presentApps = useMemo(
    () => applications.filter((app) => app.isPresent),
    [applications],
  );

  const appNameMap = useMemo(() => {
    const map = new Map<string, string>();
    for (const app of applications) {
      if (app.appName && app.appName.trim() !== '') {
        map.set(app.packageName, app.appName);
      }
    }
    return map;
  }, [applications]);

  const filteredPresentApps = useMemo(() => {
    const query = appSearch.trim().toLowerCase();
    return presentApps.filter((app) => {
      if (!query) {
        return true;
      }
      const nameMatch = (app.appName ?? '').toLowerCase().includes(query);
      const pkgMatch = app.packageName.toLowerCase().includes(query);
      return nameMatch || pkgMatch;
    });
  }, [appSearch, presentApps]);

  const getAppIneligibilityReason = (pkg: string): string | null => {
    if (isProtectedPackage(pkg)) {
      return 'Được bảo vệ';
    }
    if (activePolicyPackages.has(pkg)) {
      return 'Đã có chính sách';
    }
    return null;
  };

  // Derived eligibility warning when pre-selected package (e.g. from Applications page) isn't eligible
  const selectedPackageWarning = useMemo(() => {
    if (mode !== 'create' || !selectedPackage || applicationsLoading) {
      return null;
    }
    if (isProtectedPackage(selectedPackage)) {
      return 'Ứng dụng được chọn thuộc danh sách bảo vệ hệ thống và không thể tạo chính sách.';
    }
    if (activePolicyPackages.has(selectedPackage)) {
      return 'Ứng dụng được chọn đã có chính sách đang hoạt động. Vui lòng chỉnh sửa chính sách hiện có.';
    }
    if (!presentApps.some((app) => app.packageName === selectedPackage)) {
      return 'Ứng dụng được chọn không còn hiện diện trong inventory mới nhất của thiết bị.';
    }
    return null;
  }, [activePolicyPackages, applicationsLoading, mode, presentApps, selectedPackage]);

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !submitting && !refreshingConflict) {
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [onClose, refreshingConflict, submitting]);

  const effectiveSelectedPackage =
    mode === 'create' && selectedPackage && !applicationsLoading && !selectedPackageWarning
      ? selectedPackage
      : mode === 'edit'
        ? selectedPackage
        : '';

  const editingAppDisplayName =
    editingPolicy ? appNameMap.get(editingPolicy.packageName) ?? editingPolicy.packageName : '';

  const handleReloadLatestPolicy = async () => {
    if (mode !== 'edit' || !editingPolicy) {
      return;
    }
    setRefreshingConflict(true);
    setErrorMessage(null);
    try {
      const latest = await policyService.getPolicy(deviceId, editingPolicy.id);
      setPolicyType(latest.policyType);
      setDailyLimitInput(latest.dailyLimitMinutes !== null ? String(latest.dailyLimitMinutes) : '60');
      setEnabled(latest.enabled);
      setExpectedVersion(latest.version);
      setConflictNotice(
        `Đã tải lại phiên bản mới nhất (v${latest.version}). Vui lòng kiểm tra và lưu lại thay đổi của bạn.`,
      );
      onConflictReload(latest);
    } catch (err) {
      setErrorMessage(getErrorMessage(err));
      onConflictReload(null);
    } finally {
      setRefreshingConflict(false);
    }
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (submitting || refreshingConflict) {
      return;
    }

    setErrorMessage(null);
    setValidationError(null);
    setConflictNotice(null);

    if (mode === 'create') {
      if (!effectiveSelectedPackage) {
        setValidationError(
          selectedPackageWarning ?? 'Vui lòng chọn một ứng dụng từ danh sách inventory của thiết bị.',
        );
        return;
      }
      if (isProtectedPackage(effectiveSelectedPackage)) {
        setValidationError(
          'Ứng dụng này thuộc nhóm hệ thống được bảo vệ và không thể áp dụng chính sách hạn chế.',
        );
        return;
      }
      if (!presentApps.some((app) => app.packageName === effectiveSelectedPackage)) {
        setValidationError(
          'Ứng dụng phải hiện diện trong inventory gần nhất của thiết bị để tạo chính sách.',
        );
        return;
      }
      if (activePolicyPackages.has(effectiveSelectedPackage)) {
        setValidationError(
          'Ứng dụng này đã có một chính sách đang tồn tại. Vui lòng chỉnh sửa chính sách hiện có.',
        );
        return;
      }
    }

    let dailyLimitMinutes: number | null = null;
    if (policyType === 'DAILY_TIME_LIMIT') {
      const checked = validateDailyLimitInput(dailyLimitInput);
      if (checked.error !== null || checked.value === null) {
        setValidationError(checked.error);
        return;
      }
      dailyLimitMinutes = checked.value;
    }

    setSubmitting(true);
    try {
      if (mode === 'create') {
        const created = await policyService.createPolicy(deviceId, {
          packageName: effectiveSelectedPackage,
          policyType,
          dailyLimitMinutes,
          enabled,
        });
        onSaved(created, 'create');
      } else if (editingPolicy) {
        const updated = await policyService.updatePolicy(deviceId, editingPolicy.id, {
          policyType,
          dailyLimitMinutes,
          enabled,
          expectedVersion,
        });
        onSaved(updated, 'edit');
      }
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409 && !editingPolicy) {
        onConflictReload(null);
        setErrorMessage(getErrorMessage(err));
      } else if (err instanceof ApiClientError && err.status === 409 && editingPolicy) {
        setErrorMessage(err.message);
        setRefreshingConflict(true);
        try {
          const latest = await policyService.getPolicy(deviceId, editingPolicy.id);
          setPolicyType(latest.policyType);
          setDailyLimitInput(
            latest.dailyLimitMinutes !== null ? String(latest.dailyLimitMinutes) : '60',
          );
          setEnabled(latest.enabled);
          setExpectedVersion(latest.version);
          setConflictNotice(
            `Đã tự động tải lại phiên bản mới nhất (v${latest.version}). Hệ thống không ghi đè dữ liệu cũ — vui lòng xem lại và nhấn Lưu để thực hiện lại thay đổi.`,
          );
          onConflictReload(latest);
        } catch (reloadErr) {
          setErrorMessage(
            `${err.message} Không thể tải lại chính sách mới nhất: ${getErrorMessage(reloadErr)}`,
          );
          onConflictReload(null);
        } finally {
          setRefreshingConflict(false);
        }
      } else {
        setErrorMessage(getErrorMessage(err));
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 p-4 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-labelledby="policy-modal-title"
    >
      <div className="flex max-h-[92vh] w-full max-w-xl flex-col rounded-2xl border border-slate-200 bg-white shadow-xl dark:border-slate-800 dark:bg-slate-900">
        {/* Header */}
        <div className="flex items-start justify-between gap-4 border-b border-slate-100 px-6 py-4 dark:border-slate-800">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-indigo-100 text-indigo-600 dark:bg-indigo-950 dark:text-indigo-400">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <h2
                id="policy-modal-title"
                className="text-base font-semibold text-slate-900 dark:text-white"
              >
                {mode === 'create' ? 'Tạo chính sách mới' : 'Chỉnh sửa chính sách'}
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Thiết bị: <span className="font-medium text-slate-700 dark:text-slate-300">{deviceName}</span> (#{deviceId})
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            disabled={submitting || refreshingConflict}
            aria-label="Đóng biểu mẫu chính sách"
            className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600 disabled:opacity-50 dark:hover:bg-slate-800 dark:hover:text-slate-300"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {/* Body */}
        <form onSubmit={handleSubmit} className="flex flex-1 flex-col overflow-hidden">
          <div className="flex-1 space-y-5 overflow-y-auto px-6 py-5">
            {/* Application Selection / Read-only */}
            {mode === 'edit' && editingPolicy ? (
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5 dark:border-slate-800 dark:bg-slate-950/60">
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-[11px] font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
                      Ứng dụng áp dụng (không thể thay đổi)
                    </p>
                    <p className="mt-1 truncate text-sm font-semibold text-slate-900 dark:text-white">
                      {editingAppDisplayName}
                    </p>
                    <p className="mt-0.5 break-all font-mono text-xs text-slate-500 dark:text-slate-400">
                      {editingPolicy.packageName}
                    </p>
                  </div>
                  <span className="shrink-0 rounded-full bg-indigo-50 px-2.5 py-0.5 font-mono text-xs font-medium text-indigo-700 dark:bg-indigo-950/60 dark:text-indigo-300">
                    v{expectedVersion}
                  </span>
                </div>
              </div>
            ) : (
              <div>
                <div className="flex items-center justify-between gap-2">
                  <label
                    htmlFor="policy-app-search"
                    className="block text-sm font-medium text-slate-700 dark:text-slate-200"
                  >
                    Chọn ứng dụng từ inventory
                  </label>
                  <span className="text-xs text-slate-500 dark:text-slate-400">
                    {presentApps.length} ứng dụng hiện diện
                  </span>
                </div>

                {applicationsLoading ? (
                  <div className="mt-2 flex items-center gap-2 rounded-xl border border-slate-200 bg-slate-50 px-4 py-6 text-sm text-slate-500 dark:border-slate-800 dark:bg-slate-950/40 dark:text-slate-400">
                    <Loader2 className="h-4 w-4 animate-spin text-indigo-600" />
                    Đang tải danh sách ứng dụng đã đồng bộ...
                  </div>
                ) : applicationsError ? (
                  <div className="mt-2 flex items-center justify-between gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300">
                    <span>{applicationsError}</span>
                    {onRetryLoadApps ? (
                      <button
                        type="button"
                        onClick={onRetryLoadApps}
                        className="inline-flex shrink-0 items-center gap-1 rounded-lg bg-rose-600 px-2.5 py-1.5 font-medium text-white hover:bg-rose-700"
                      >
                        <RefreshCw className="h-3.5 w-3.5" />
                        Thử lại
                      </button>
                    ) : null}
                  </div>
                ) : presentApps.length === 0 ? (
                  <div className="mt-2 rounded-xl border border-dashed border-slate-300 bg-slate-50 px-4 py-5 text-center text-xs text-slate-600 dark:border-slate-700 dark:bg-slate-950/40 dark:text-slate-400">
                    Thiết bị chưa có ứng dụng nào hiện diện trong inventory gần nhất. Vui lòng chờ
                    Android TV Agent đồng bộ danh sách ứng dụng trước khi tạo chính sách.
                  </div>
                ) : (
                  <div className="mt-2 space-y-2">
                    <div className="relative">
                      <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                      <input
                        id="policy-app-search"
                        type="text"
                        value={appSearch}
                        onChange={(e) => setAppSearch(e.target.value)}
                        placeholder="Tìm theo tên ứng dụng hoặc package name..."
                        className="block w-full rounded-lg border border-slate-300 bg-white py-2 pl-9 pr-3 text-sm text-slate-900 placeholder-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white dark:placeholder-slate-500"
                      />
                    </div>

                    <div className="max-h-48 overflow-y-auto rounded-xl border border-slate-200 bg-white dark:border-slate-700 dark:bg-slate-950">
                      {filteredPresentApps.length === 0 ? (
                        <p className="px-4 py-4 text-center text-xs text-slate-500 dark:text-slate-400">
                          Không tìm thấy ứng dụng phù hợp.
                        </p>
                      ) : (
                        <ul className="divide-y divide-slate-100 dark:divide-slate-800">
                          {filteredPresentApps.map((app) => {
                            const reason = getAppIneligibilityReason(app.packageName);
                            const disabled = reason !== null;
                            const isSelected = effectiveSelectedPackage === app.packageName;
                            const displayName =
                              app.appName && app.appName.trim() !== ''
                                ? app.appName
                                : app.packageName;

                            return (
                              <li key={app.packageName}>
                                <button
                                  type="button"
                                  disabled={disabled}
                                  onClick={() => {
                                    setSelectedPackage(app.packageName);
                                    setValidationError(null);
                                  }}
                                  className={`flex w-full items-center justify-between gap-3 px-3.5 py-2.5 text-left transition ${
                                    disabled
                                      ? 'cursor-not-allowed bg-slate-50/70 opacity-60 dark:bg-slate-900/50'
                                      : isSelected
                                        ? 'bg-indigo-50 text-indigo-900 dark:bg-indigo-950/60 dark:text-indigo-100'
                                        : 'hover:bg-slate-50 dark:hover:bg-slate-800/50'
                                  }`}
                                >
                                  <div className="min-w-0">
                                    <p className="truncate text-sm font-medium text-slate-900 dark:text-white">
                                      {displayName}
                                    </p>
                                    <p className="truncate font-mono text-[11px] text-slate-500 dark:text-slate-400">
                                      {app.packageName}
                                    </p>
                                  </div>
                                  {reason ? (
                                    <span
                                      className={`shrink-0 rounded-full px-2 py-0.5 text-[10px] font-medium ${
                                        reason === 'Được bảo vệ'
                                          ? 'bg-amber-100 text-amber-800 dark:bg-amber-950/60 dark:text-amber-300'
                                          : 'bg-slate-200 text-slate-700 dark:bg-slate-800 dark:text-slate-300'
                                      }`}
                                    >
                                      {reason}
                                    </span>
                                  ) : isSelected ? (
                                    <span className="shrink-0 rounded-full bg-indigo-600 px-2 py-0.5 text-[10px] font-semibold text-white">
                                      Đã chọn
                                    </span>
                                  ) : null}
                                </button>
                              </li>
                            );
                          })}
                        </ul>
                      )}
                    </div>

                    {applicationsTruncated ? (
                      <p className="text-[11px] text-amber-600 dark:text-amber-400">
                        Danh sách inventory quá lớn, chỉ hiển thị tối đa số trang giới hạn.
                      </p>
                    ) : null}
                    <p className="text-[11px] text-slate-500 dark:text-slate-400">
                      Chỉ các ứng dụng hiện diện trong inventory gần nhất và không thuộc danh sách
                      hệ thống bảo vệ mới có thể áp dụng chính sách.
                    </p>
                  </div>
                )}
              </div>
            )}

            {/* Policy Type */}
            <fieldset>
              <legend className="text-sm font-medium text-slate-700 dark:text-slate-200">
                Loại chính sách
              </legend>
              <div className="mt-2 grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                <label
                  className={`flex cursor-pointer items-start gap-3 rounded-xl border p-3.5 transition ${
                    policyType === 'DAILY_TIME_LIMIT'
                      ? 'border-indigo-500 bg-indigo-50/70 ring-1 ring-indigo-500 dark:border-indigo-500 dark:bg-indigo-950/40'
                      : 'border-slate-200 bg-white hover:border-slate-300 dark:border-slate-700 dark:bg-slate-950/40 dark:hover:border-slate-600'
                  }`}
                >
                  <input
                    type="radio"
                    name="policyType"
                    value="DAILY_TIME_LIMIT"
                    checked={policyType === 'DAILY_TIME_LIMIT'}
                    onChange={() => {
                      setPolicyType('DAILY_TIME_LIMIT');
                      setValidationError(null);
                    }}
                    className="mt-0.5 text-indigo-600 focus:ring-indigo-500"
                  />
                  <div>
                    <p className="flex items-center gap-1.5 text-sm font-semibold text-slate-900 dark:text-white">
                      <Clock className="h-4 w-4 text-indigo-600 dark:text-indigo-400" />
                      Giới hạn thời gian hằng ngày
                    </p>
                    <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
                      Từ 1 đến 1440 phút mỗi ngày.
                    </p>
                  </div>
                </label>

                <label
                  className={`flex cursor-pointer items-start gap-3 rounded-xl border p-3.5 transition ${
                    policyType === 'ALWAYS_RESTRICTED'
                      ? 'border-rose-500 bg-rose-50/70 ring-1 ring-rose-500 dark:border-rose-500 dark:bg-rose-950/40'
                      : 'border-slate-200 bg-white hover:border-slate-300 dark:border-slate-700 dark:bg-slate-950/40 dark:hover:border-slate-600'
                  }`}
                >
                  <input
                    type="radio"
                    name="policyType"
                    value="ALWAYS_RESTRICTED"
                    checked={policyType === 'ALWAYS_RESTRICTED'}
                    onChange={() => {
                      setPolicyType('ALWAYS_RESTRICTED');
                      setValidationError(null);
                    }}
                    className="mt-0.5 text-rose-600 focus:ring-rose-500"
                  />
                  <div>
                    <p className="flex items-center gap-1.5 text-sm font-semibold text-slate-900 dark:text-white">
                      <ShieldBan className="h-4 w-4 text-rose-600 dark:text-rose-400" />
                      Luôn hạn chế
                    </p>
                    <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
                      Không yêu cầu giới hạn số phút.
                    </p>
                  </div>
                </label>
              </div>
            </fieldset>

            {/* Daily Limit Minutes */}
            {policyType === 'DAILY_TIME_LIMIT' ? (
              <div>
                <label
                  htmlFor="daily-limit-input"
                  className="block text-sm font-medium text-slate-700 dark:text-slate-200"
                >
                  Giới hạn mỗi ngày (phút)
                </label>
                <div className="mt-2 flex flex-wrap gap-2">
                  {QUICK_DAILY_LIMIT_PRESETS.map((minutes) => {
                    const active = dailyLimitInput.trim() === String(minutes);
                    return (
                      <button
                        key={minutes}
                        type="button"
                        onClick={() => {
                          setDailyLimitInput(String(minutes));
                          setValidationError(null);
                        }}
                        className={`rounded-lg border px-3 py-1.5 text-xs font-medium transition ${
                          active
                            ? 'border-indigo-500 bg-indigo-600 text-white'
                            : 'border-slate-200 bg-white text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700'
                        }`}
                      >
                        {minutes} phút
                      </button>
                    );
                  })}
                </div>
                <div className="mt-2.5 flex items-center gap-2">
                  <input
                    id="daily-limit-input"
                    type="number"
                    inputMode="numeric"
                    min={MIN_DAILY_LIMIT_MINUTES}
                    max={MAX_DAILY_LIMIT_MINUTES}
                    step={1}
                    value={dailyLimitInput}
                    onChange={(e) => {
                      setDailyLimitInput(e.target.value);
                      setValidationError(null);
                    }}
                    placeholder="Nhập từ 1 đến 1440"
                    className="block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
                  />
                  <span className="shrink-0 text-sm text-slate-500 dark:text-slate-400">
                    phút/ngày
                  </span>
                </div>
                <p className="mt-1 text-[11px] text-slate-500 dark:text-slate-400">
                  Số nguyên hợp lệ từ {MIN_DAILY_LIMIT_MINUTES} đến {MAX_DAILY_LIMIT_MINUTES} phút
                  (24 giờ).
                </p>
              </div>
            ) : (
              <div className="rounded-xl border border-slate-200 bg-slate-50 px-3.5 py-2.5 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-950/50 dark:text-slate-300">
                Chính sách <strong>Luôn hạn chế</strong> không đặt giới hạn số phút (gửi{' '}
                <code className="rounded bg-slate-200/70 px-1 py-0.5 font-mono text-[11px] dark:bg-slate-800">
                  dailyLimitMinutes: null
                </code>{' '}
                theo đúng hợp đồng Backend).
              </div>
            )}

            {/* Enabled toggle */}
            <div className="flex items-center justify-between rounded-xl border border-slate-200 px-4 py-3 dark:border-slate-800">
              <div>
                <p className="text-sm font-medium text-slate-900 dark:text-white">
                  Trạng thái kích hoạt
                </p>
                <p className="text-xs text-slate-500 dark:text-slate-400">
                  {enabled
                    ? 'Chính sách đang bật và sẽ được gửi khi Android TV đồng bộ.'
                    : 'Chính sách tạm tắt (vẫn lưu trên máy chủ).'}
                </p>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={enabled}
                aria-label="Bật hoặc tắt chính sách"
                onClick={() => setEnabled((prev) => !prev)}
                className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 dark:focus:ring-offset-slate-900 ${
                  enabled ? 'bg-indigo-600' : 'bg-slate-300 dark:bg-slate-700'
                }`}
              >
                <span
                  className={`pointer-events-none inline-block h-5 w-5 transform rounded-full bg-white shadow transition ${
                    enabled ? 'translate-x-5' : 'translate-x-0'
                  }`}
                />
              </button>
            </div>

            {/* Notices & Errors */}
            {validationError ?? selectedPackageWarning ? (
              <div className="flex items-start gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2.5 text-xs text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-300">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{validationError ?? selectedPackageWarning}</span>
              </div>
            ) : null}

            {errorMessage ? (
              <div className="flex items-start justify-between gap-3 rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-xs text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300">
                <div className="flex items-start gap-2">
                  <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{errorMessage}</span>
                </div>
                {mode === 'edit' && editingPolicy ? (
                  <button
                    type="button"
                    onClick={() => void handleReloadLatestPolicy()}
                    disabled={refreshingConflict}
                    className="inline-flex shrink-0 items-center gap-1 rounded-md border border-rose-300 bg-white px-2 py-1 font-medium text-rose-700 hover:bg-rose-50 disabled:opacity-50 dark:border-rose-800 dark:bg-slate-900 dark:text-rose-300"
                  >
                    <RefreshCw className={`h-3 w-3 ${refreshingConflict ? 'animate-spin' : ''}`} />
                    Tải lại
                  </button>
                ) : null}
              </div>
            ) : null}

            {conflictNotice ? (
              <div className="flex items-start gap-2 rounded-lg border border-indigo-200 bg-indigo-50 px-3 py-2.5 text-xs text-indigo-800 dark:border-indigo-900/60 dark:bg-indigo-950/40 dark:text-indigo-200">
                <RefreshCw className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{conflictNotice}</span>
              </div>
            ) : null}
          </div>

          {/* Footer */}
          <div className="flex items-center justify-end gap-2.5 border-t border-slate-100 px-6 py-4 dark:border-slate-800">
            <button
              type="button"
              onClick={onClose}
              disabled={submitting || refreshingConflict}
              className="rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={
                submitting ||
                refreshingConflict ||
                (mode === 'create' && (applicationsLoading || presentApps.length === 0))
              }
              className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700 disabled:opacity-60"
            >
              {submitting ? <Loader2 className="h-4 w-4 animate-spin" /> : null}
              {mode === 'create' ? 'Tạo chính sách' : 'Lưu thay đổi'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
