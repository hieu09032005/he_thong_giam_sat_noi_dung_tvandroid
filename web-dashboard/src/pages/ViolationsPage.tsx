import {
  AlertTriangle,
  Calendar,
  ChevronLeft,
  ChevronRight,
  Clock,
  Info,
  RefreshCw,
  ShieldAlert,
  ShieldBan,
  Tv,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { EmptyState, ErrorState, LoadingState } from '../components/StateFeedback';
import { useLinkedDevices } from '../hooks/useLinkedDevices';
import { getErrorMessage, isRequestCanceled } from '../services/apiClient';
import { monitoringService } from '../services/monitoringService';
import { policyService } from '../services/policyService';
import type { ApplicationResponse, ViolationResponse, ViolationType } from '../types/api';
import {
  formatCalendarDate,
  formatDateTime,
  formatDurationMs,
  getCalendarDaysBetween,
  shiftLocalIsoDate,
  toLocalIsoDate,
} from '../utils/formatters';
import {
  ANDROID_PACKAGE_REGEX,
  formatMinutesAsLabel,
  getViolationTypeLabel,
} from '../utils/policies';

type DatePreset = 'TODAY' | 'LAST_7_DAYS' | 'CUSTOM';
type ViolationTypeFilter = '' | ViolationType;

const PAGE_SIZE = 25;

export function ViolationsPage() {
  const {
    devices,
    loading: devicesLoading,
    error: devicesError,
    selectedDeviceId,
    setSelectedDeviceId,
    reloadDevices,
  } = useLinkedDevices();

  const [preset, setPreset] = useState<DatePreset>('LAST_7_DAYS');
  const [fromDate, setFromDate] = useState(() => shiftLocalIsoDate(new Date(), -6));
  const [toDate, setToDate] = useState(() => toLocalIsoDate(new Date()));
  const [packageFilter, setPackageFilter] = useState('');
  const [violationTypeFilter, setViolationTypeFilter] = useState<ViolationTypeFilter>('');

  const [page, setPage] = useState(0);
  const [items, setItems] = useState<ViolationResponse[]>([]);
  const [hasNext, setHasNext] = useState(false);

  const [applications, setApplications] = useState<ApplicationResponse[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const requestIdRef = useRef(0);
  const appsRequestIdRef = useRef(0);

  const rangeValidationError = useMemo(() => {
    const diff = getCalendarDaysBetween(fromDate, toDate);
    if (diff === null) {
      return 'Vui lòng chọn đầy đủ ngày bắt đầu và ngày kết thúc hợp lệ.';
    }
    if (diff < 0) {
      return 'Ngày bắt đầu không được sau ngày kết thúc.';
    }
    if (diff > 30) {
      return 'Khoảng thời gian tra cứu vi phạm tối đa 31 ngày (theo giới hạn Backend).';
    }
    return null;
  }, [fromDate, toDate]);

  const validPackageFilter = useMemo(() => {
    const trimmed = packageFilter.trim();
    if (!trimmed) {
      return '';
    }
    return ANDROID_PACKAGE_REGEX.test(trimmed) ? trimmed : '';
  }, [packageFilter]);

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
    (violation: ViolationResponse) => {
      const fromInventory = appNameMap.get(violation.packageName);
      if (fromInventory) {
        return fromInventory;
      }
      if (violation.appName && violation.appName.trim() !== '') {
        return violation.appName;
      }
      return violation.packageName;
    },
    [appNameMap],
  );

  const handlePresetChange = (nextPreset: DatePreset) => {
    setPreset(nextPreset);
    const now = new Date();
    const today = toLocalIsoDate(now);
    if (nextPreset === 'TODAY') {
      setFromDate(today);
      setToDate(today);
      setPage(0);
    } else if (nextPreset === 'LAST_7_DAYS') {
      setFromDate(shiftLocalIsoDate(now, -6));
      setToDate(today);
      setPage(0);
    }
  };

  const handleDeviceChange = useCallback(
    (nextId: number) => {
      setItems([]);
      setHasNext(false);
      setApplications([]);
      setPackageFilter('');
      setPage(0);
      setError(null);
      setSelectedDeviceId(nextId);
    },
    [setSelectedDeviceId],
  );

  // Load device inventory to resolve app names & populate package filter
  useEffect(() => {
    if (selectedDeviceId === null) {
      return;
    }

    const controller = new AbortController();
    const currentId = ++appsRequestIdRef.current;

    monitoringService
      .getAllApplications(selectedDeviceId, true, controller.signal)
      .then((result) => {
        if (appsRequestIdRef.current === currentId) {
          setApplications(result.items);
        }
      })
      .catch((err) => {
        if (appsRequestIdRef.current === currentId && !isRequestCanceled(err)) {
          setApplications([]);
        }
      });

    return () => {
      controller.abort();
    };
  }, [selectedDeviceId]);

  // Load violations
  useEffect(() => {
    if (selectedDeviceId === null || rangeValidationError !== null) {
      return;
    }

    const controller = new AbortController();
    const currentRequestId = ++requestIdRef.current;

    const run = async () => {
      setLoading(true);
      setError(null);

      try {
        const result = await policyService.listViolations(
          selectedDeviceId,
          {
            from: fromDate,
            to: toDate,
            packageName: validPackageFilter || undefined,
            violationType: violationTypeFilter || undefined,
            page,
            size: PAGE_SIZE,
          },
          controller.signal,
        );
        if (requestIdRef.current !== currentRequestId) {
          return;
        }
        setItems(result.items);
        setHasNext(result.hasNext);
      } catch (err) {
        if (requestIdRef.current !== currentRequestId || isRequestCanceled(err)) {
          return;
        }
        setItems([]);
        setHasNext(false);
        setError(getErrorMessage(err));
      } finally {
        if (requestIdRef.current === currentRequestId) {
          setLoading(false);
        }
      }
    };

    void run();

    return () => {
      controller.abort();
    };
  }, [
    fromDate,
    page,
    rangeValidationError,
    reloadNonce,
    selectedDeviceId,
    toDate,
    validPackageFilter,
    violationTypeFilter,
  ]);

  const sortedAppOptions = useMemo(() => {
    const map = new Map<string, string>();
    for (const app of applications) {
      if (ANDROID_PACKAGE_REGEX.test(app.packageName)) {
        map.set(
          app.packageName,
          app.appName && app.appName.trim() !== '' ? app.appName : app.packageName,
        );
      }
    }
    for (const v of items) {
      if (!map.has(v.packageName) && ANDROID_PACKAGE_REGEX.test(v.packageName)) {
        map.set(v.packageName, getAppDisplayName(v));
      }
    }
    return Array.from(map.entries())
      .map(([packageName, displayName]) => ({ packageName, displayName }))
      .sort((a, b) => a.displayName.localeCompare(b.displayName, 'vi'));
  }, [applications, getAppDisplayName, items]);

  const hasActiveFilters = packageFilter !== '' || violationTypeFilter !== '';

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
        description="Vui lòng ghép nối ít nhất một Android TV trong mục Thiết bị để theo dõi lịch sử vi phạm chính sách."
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
          <h2 className="text-xl font-bold text-slate-900 dark:text-white">
            Lịch sử vi phạm chính sách
          </h2>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Nhật ký các sự kiện vi phạm do Android TV Agent ghi nhận và đồng bộ lên máy chủ (mới
            nhất trước).
          </p>
        </div>

        <button
          type="button"
          onClick={() => setReloadNonce((n) => n + 1)}
          disabled={loading || rangeValidationError !== null}
          className="inline-flex items-center justify-center gap-2 rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-xs transition hover:bg-slate-50 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          Làm mới
        </button>
      </div>

      {/* Filters */}
      <div className="rounded-xl border border-slate-200 bg-white p-4 shadow-xs dark:border-slate-800 dark:bg-slate-900">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-12">
          <div className="md:col-span-4">
            <label
              htmlFor="violations-device-select"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Chọn Android TV
            </label>
            <select
              id="violations-device-select"
              value={selectedDeviceId ?? ''}
              onChange={(e) => handleDeviceChange(Number(e.target.value))}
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
              htmlFor="violations-app-filter"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Lọc theo ứng dụng
            </label>
            <select
              id="violations-app-filter"
              value={packageFilter}
              onChange={(e) => {
                setPackageFilter(e.target.value);
                setPage(0);
              }}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
            >
              <option value="">Tất cả ứng dụng</option>
              {sortedAppOptions.map((app) => (
                <option key={app.packageName} value={app.packageName}>
                  {app.displayName === app.packageName
                    ? app.packageName
                    : `${app.displayName} (${app.packageName})`}
                </option>
              ))}
            </select>
          </div>

          <div className="md:col-span-4">
            <label
              htmlFor="violations-type-filter"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Loại vi phạm
            </label>
            <select
              id="violations-type-filter"
              value={violationTypeFilter}
              onChange={(e) => {
                setViolationTypeFilter(e.target.value as ViolationTypeFilter);
                setPage(0);
              }}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
            >
              <option value="">Tất cả loại vi phạm</option>
              <option value="LIMIT_REACHED">Đạt giới hạn thời gian</option>
              <option value="RESTRICTED">Ứng dụng bị hạn chế</option>
            </select>
          </div>
        </div>

        {/* Date range controls */}
        <div className="mt-4 flex flex-wrap items-end gap-3 border-t border-slate-100 pt-4 dark:border-slate-800">
          <div>
            <span className="block text-xs font-medium text-slate-600 dark:text-slate-400">
              Khoảng thời gian
            </span>
            <div className="mt-1.5 inline-flex rounded-lg border border-slate-200 bg-slate-50 p-0.5 dark:border-slate-700 dark:bg-slate-950">
              {(
                [
                  { value: 'TODAY', label: 'Hôm nay' },
                  { value: 'LAST_7_DAYS', label: '7 ngày gần nhất' },
                  { value: 'CUSTOM', label: 'Tùy chỉnh' },
                ] as const
              ).map((option) => (
                <button
                  key={option.value}
                  type="button"
                  onClick={() => handlePresetChange(option.value)}
                  className={`rounded-md px-3 py-1.5 text-xs font-medium transition ${
                    preset === option.value
                      ? 'bg-white text-indigo-600 shadow-xs dark:bg-slate-800 dark:text-indigo-400'
                      : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'
                  }`}
                >
                  {option.label}
                </button>
              ))}
            </div>
          </div>

          <div className="flex flex-wrap items-end gap-2">
            <div>
              <label
                htmlFor="violations-from"
                className="flex items-center gap-1 text-xs font-medium text-slate-600 dark:text-slate-400"
              >
                <Calendar className="h-3.5 w-3.5" />
                Từ ngày
              </label>
              <input
                id="violations-from"
                type="date"
                value={fromDate}
                onChange={(e) => {
                  setPreset('CUSTOM');
                  setFromDate(e.target.value);
                  setPage(0);
                }}
                className="mt-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
              />
            </div>

            <div>
              <label
                htmlFor="violations-to"
                className="flex items-center gap-1 text-xs font-medium text-slate-600 dark:text-slate-400"
              >
                <Calendar className="h-3.5 w-3.5" />
                Đến ngày
              </label>
              <input
                id="violations-to"
                type="date"
                value={toDate}
                onChange={(e) => {
                  setPreset('CUSTOM');
                  setToDate(e.target.value);
                  setPage(0);
                }}
                className="mt-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
              />
            </div>
          </div>

          <span className="ml-auto text-xs text-slate-500 dark:text-slate-400">
            Đang xem: <strong className="text-slate-700 dark:text-slate-200">{formatCalendarDate(fromDate)}</strong> –{' '}
            <strong className="text-slate-700 dark:text-slate-200">{formatCalendarDate(toDate)}</strong>
            {' '}(tối đa 31 ngày)
          </span>
        </div>

        {rangeValidationError ? (
          <div className="mt-3 flex items-center gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-300">
            <AlertTriangle className="h-4 w-4 shrink-0" />
            <span>{rangeValidationError}</span>
          </div>
        ) : null}
      </div>

      {/* Content */}
      {rangeValidationError ? null : loading ? (
        <LoadingState message="Đang tải lịch sử vi phạm..." />
      ) : error ? (
        <ErrorState
          message={error}
          onRetry={() => {
            void reloadDevices();
            setReloadNonce((n) => n + 1);
          }}
        />
      ) : items.length === 0 ? (
        <EmptyState
          title={
            hasActiveFilters
              ? 'Không có sự kiện vi phạm phù hợp'
              : 'Chưa ghi nhận vi phạm trong khoảng thời gian này'
          }
          description={
            hasActiveFilters
              ? 'Thử thay đổi bộ lọc ứng dụng, loại vi phạm hoặc mở rộng khoảng thời gian (tối đa 31 ngày).'
              : 'Không có sự kiện vi phạm chính sách nào được đồng bộ lên Backend trong khoảng ngày đã chọn.'
          }
          icon={<ShieldAlert className="h-6 w-6" />}
          action={
            hasActiveFilters ? (
              <button
                type="button"
                onClick={() => {
                  setPackageFilter('');
                  setViolationTypeFilter('');
                  setPage(0);
                }}
                className="rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
              >
                Xóa bộ lọc
              </button>
            ) : undefined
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
                    Loại vi phạm
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Thời điểm xảy ra
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Thời gian quan sát được
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Giới hạn thời gian
                  </th>
                  <th scope="col" className="px-5 py-3.5">
                    Chính sách liên quan
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                {items.map((violation) => {
                  const displayName = getAppDisplayName(violation);
                  const isLimitReached = violation.violationType === 'LIMIT_REACHED';

                  return (
                    <tr
                      key={violation.id}
                      className="transition hover:bg-slate-50/70 dark:hover:bg-slate-800/40"
                    >
                      <td className="px-5 py-4">
                        <div className="font-semibold text-slate-900 dark:text-white">
                          {displayName}
                        </div>
                        <div className="mt-0.5 break-all font-mono text-xs text-slate-500 dark:text-slate-400">
                          {violation.packageName}
                        </div>
                      </td>

                      <td className="px-5 py-4">
                        <span
                          className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ${
                            isLimitReached
                              ? 'bg-amber-50 text-amber-800 dark:bg-amber-950/60 dark:text-amber-300'
                              : 'bg-rose-50 text-rose-700 dark:bg-rose-950/60 dark:text-rose-300'
                          }`}
                        >
                          {isLimitReached ? (
                            <Clock className="h-3.5 w-3.5" />
                          ) : (
                            <ShieldBan className="h-3.5 w-3.5" />
                          )}
                          {getViolationTypeLabel(violation.violationType)}
                        </span>
                      </td>

                      <td className="px-5 py-4 text-xs">
                        <div className="font-medium text-slate-900 dark:text-slate-100">
                          {formatDateTime(violation.occurredAt)}
                        </div>
                        <div className="mt-0.5 text-slate-500 dark:text-slate-400">
                          Ngày sử dụng: {formatCalendarDate(violation.usageDate)}
                        </div>
                        <div className="mt-0.5 text-[11px] text-slate-400 dark:text-slate-500">
                          Nhận lúc: {formatDateTime(violation.receivedAt)}
                        </div>
                      </td>

                      <td className="px-5 py-4 text-xs font-medium text-slate-800 dark:text-slate-200">
                        {formatDurationMs(violation.observedUsageMillis)}
                      </td>

                      <td className="px-5 py-4 text-xs text-slate-700 dark:text-slate-300">
                        {violation.dailyLimitMinutes !== null
                          ? formatMinutesAsLabel(violation.dailyLimitMinutes)
                          : 'Không áp dụng'}
                      </td>

                      <td className="px-5 py-4 text-xs text-slate-600 dark:text-slate-300">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <span className="inline-flex rounded-md bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-medium text-slate-700 dark:bg-slate-800 dark:text-slate-300">
                            v{violation.policyVersion}
                          </span>
                          {violation.policyId !== null ? (
                            <span className="font-mono text-[11px] text-slate-500 dark:text-slate-400">
                              ID #{violation.policyId}
                            </span>
                          ) : (
                            <span className="text-[11px] text-slate-500 dark:text-slate-400">
                              Chính sách cục bộ / không khớp ID máy chủ
                            </span>
                          )}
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
              Trang <strong className="text-slate-900 dark:text-white">{page + 1}</strong> ·{' '}
              {items.length} sự kiện trên trang này
            </span>

            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                disabled={page === 0 || loading}
                className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
              >
                <ChevronLeft className="h-4 w-4" />
                Trước
              </button>
              <button
                type="button"
                onClick={() => setPage((p) => p + 1)}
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

      {/* Clarification note */}
      <div className="flex items-start gap-2.5 rounded-xl border border-slate-200 bg-white px-4 py-3 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300">
        <Info className="mt-0.5 h-4 w-4 shrink-0 text-indigo-600 dark:text-indigo-400" />
        <p>
          Sự kiện vi phạm phản ánh thời điểm Agent phát hiện ứng dụng đạt giới hạn hoặc bị hạn chế
          và gửi bằng chứng lên máy chủ; <strong>không phải</strong> xác nhận ứng dụng đã bị khóa
          thành công nếu dữ liệu Backend không ghi nhận trạng thái đó. Ngày sử dụng (
          <code className="font-mono text-[11px]">usageDate</code>) giữ nguyên theo múi giờ của
          Android TV Agent.
        </p>
      </div>
    </div>
  );
}
