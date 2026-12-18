import {
  AppWindow,
  ChevronLeft,
  ChevronRight,
  Info,
  RefreshCw,
  Search,
  ShieldCheck,
  Tv,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { EmptyState, ErrorState, LoadingState } from '../components/StateFeedback';
import { useLinkedDevices } from '../hooks/useLinkedDevices';
import { getErrorMessage, isRequestCanceled } from '../services/apiClient';
import { monitoringService } from '../services/monitoringService';
import type { ApplicationResponse } from '../types/api';
import { formatDateTime } from '../utils/formatters';
import { isProtectedPackage } from '../utils/policies';

type AppTypeFilter = 'ALL' | 'USER' | 'SYSTEM';

const PAGE_SIZE = 25;

export function ApplicationsPage() {
  const {
    devices,
    loading: devicesLoading,
    error: devicesError,
    selectedDeviceId,
    setSelectedDeviceId,
    reloadDevices,
  } = useLinkedDevices();

  const [searchQuery, setSearchQuery] = useState('');
  const [typeFilter, setTypeFilter] = useState<AppTypeFilter>('ALL');
  const [includeAbsent, setIncludeAbsent] = useState(false);

  // Server pagination state (used when search === '' && typeFilter === 'ALL')
  const [serverPage, setServerPage] = useState(0);
  const [serverItems, setServerItems] = useState<ApplicationResponse[]>([]);
  const [serverHasNext, setServerHasNext] = useState(false);

  // Full dataset state (used when searching or filtering System/User)
  const [fullItems, setFullItems] = useState<ApplicationResponse[]>([]);
  const [fullTruncated, setFullTruncated] = useState(false);
  const [clientPage, setClientPage] = useState(0);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);
  const requestIdRef = useRef(0);

  const isClientFilterActive = searchQuery.trim() !== '' || typeFilter !== 'ALL';

  const resetPagesOnDeviceSwitch = useCallback((nextDeviceId: number) => {
    setServerItems([]);
    setFullItems([]);
    setServerHasNext(false);
    setFullTruncated(false);
    setServerPage(0);
    setClientPage(0);
    setError(null);
    setSelectedDeviceId(nextDeviceId);
  }, [setSelectedDeviceId]);

  useEffect(() => {
    if (selectedDeviceId === null) {
      return;
    }

    const controller = new AbortController();
    const currentRequestId = ++requestIdRef.current;

    const run = async () => {
      setLoading(true);
      setError(null);

      try {
        if (isClientFilterActive) {
          const result = await monitoringService.getAllApplications(
            selectedDeviceId,
            includeAbsent,
            controller.signal,
          );
          if (requestIdRef.current !== currentRequestId) {
            return;
          }
          setFullItems(result.items);
          setFullTruncated(result.truncated);
          setServerItems([]);
        } else {
          const pageData = await monitoringService.getApplications(
            selectedDeviceId,
            { includeAbsent, page: serverPage, size: PAGE_SIZE },
            controller.signal,
          );
          if (requestIdRef.current !== currentRequestId) {
            return;
          }
          setServerItems(pageData.items);
          setServerHasNext(pageData.hasNext);
          setFullItems([]);
          setFullTruncated(false);
        }
      } catch (err) {
        if (requestIdRef.current !== currentRequestId || isRequestCanceled(err)) {
          return;
        }
        setServerItems([]);
        setFullItems([]);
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
  }, [includeAbsent, isClientFilterActive, reloadNonce, selectedDeviceId, serverPage]);

  const filteredItems = useMemo(() => {
    if (!isClientFilterActive) {
      return serverItems;
    }
    const query = searchQuery.trim().toLowerCase();
    return fullItems.filter((app) => {
      if (typeFilter === 'SYSTEM' && app.isSystemApp !== true) {
        return false;
      }
      if (typeFilter === 'USER' && app.isSystemApp !== false) {
        return false;
      }
      if (!query) {
        return true;
      }
      const nameMatch = (app.appName ?? '').toLowerCase().includes(query);
      const packageMatch = app.packageName.toLowerCase().includes(query);
      return nameMatch || packageMatch;
    });
  }, [fullItems, isClientFilterActive, searchQuery, serverItems, typeFilter]);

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

  const handlePreviousPage = () => {
    if (!hasPrevious) {
      return;
    }
    if (isClientFilterActive) {
      setClientPage((p) => Math.max(0, p - 1));
    } else {
      setServerPage((p) => Math.max(0, p - 1));
    }
  };

  const handleNextPage = () => {
    if (!hasNext) {
      return;
    }
    if (isClientFilterActive) {
      setClientPage((p) => p + 1);
    } else {
      setServerPage((p) => p + 1);
    }
  };

  const handleRefresh = () => {
    setReloadNonce((n) => n + 1);
  };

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
        description="Vui lòng ghép nối ít nhất một Android TV trong mục Thiết bị để xem danh sách ứng dụng đã đồng bộ."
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
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div>
          <h2 className="text-xl font-bold text-slate-900 dark:text-white">
            Danh sách ứng dụng
          </h2>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Theo dõi các ứng dụng launchable được Android TV Agent đồng bộ lên Backend.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {selectedDeviceId !== null ? (
            <Link
              to={`/policies?deviceId=${selectedDeviceId}`}
              className="inline-flex items-center justify-center gap-2 rounded-lg border border-indigo-200 bg-indigo-50 px-4 py-2 text-sm font-medium text-indigo-700 transition hover:bg-indigo-100 dark:border-indigo-900/60 dark:bg-indigo-950/50 dark:text-indigo-300 dark:hover:bg-indigo-950"
            >
              <ShieldCheck className="h-4 w-4" />
              Chính sách thiết bị
            </Link>
          ) : null}
          <button
            type="button"
            onClick={handleRefresh}
            disabled={loading}
            className="inline-flex items-center justify-center gap-2 rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-xs transition hover:bg-slate-50 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            Làm mới
          </button>
        </div>
      </div>

      {/* Filters bar */}
      <div className="rounded-xl border border-slate-200 bg-white p-4 shadow-xs dark:border-slate-800 dark:bg-slate-900">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-12">
          <div className="md:col-span-4">
            <label
              htmlFor="apps-device-select"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Chọn Android TV
            </label>
            <select
              id="apps-device-select"
              value={selectedDeviceId ?? ''}
              onChange={(e) => resetPagesOnDeviceSwitch(Number(e.target.value))}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
            >
              {devices.map((device) => (
                <option key={device.id} value={device.id}>
                  {device.deviceName} (#{device.id})
                </option>
              ))}
            </select>
          </div>

          <div className="md:col-span-5">
            <label
              htmlFor="apps-search"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Tìm kiếm theo tên hoặc package name
            </label>
            <div className="relative mt-1.5">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
              <input
                id="apps-search"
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
            <span className="block text-xs font-medium text-slate-600 dark:text-slate-400">
              Phân loại ứng dụng
            </span>
            <div className="mt-1.5 grid grid-cols-3 rounded-lg border border-slate-200 bg-slate-50 p-0.5 dark:border-slate-700 dark:bg-slate-950">
              {(
                [
                  { value: 'ALL', label: 'Tất cả' },
                  { value: 'USER', label: 'Người dùng' },
                  { value: 'SYSTEM', label: 'Hệ thống' },
                ] as const
              ).map((option) => (
                <button
                  key={option.value}
                  type="button"
                  onClick={() => {
                    setTypeFilter(option.value);
                    setClientPage(0);
                  }}
                  className={`rounded-md px-2 py-1.5 text-xs font-medium transition ${
                    typeFilter === option.value
                      ? 'bg-white text-indigo-600 shadow-xs dark:bg-slate-800 dark:text-indigo-400'
                      : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-200'
                  }`}
                >
                  {option.label}
                </button>
              ))}
            </div>
          </div>
        </div>

        <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-3 dark:border-slate-800">
          <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-600 dark:text-slate-300">
            <input
              type="checkbox"
              checked={includeAbsent}
              onChange={(e) => {
                setIncludeAbsent(e.target.checked);
                setServerPage(0);
                setClientPage(0);
              }}
              className="h-4 w-4 rounded border-slate-300 text-indigo-600 focus:ring-indigo-500 dark:border-slate-700 dark:bg-slate-950"
            />
            <span>Bao gồm ứng dụng không còn xuất hiện trong inventory gần nhất</span>
          </label>

          {isClientFilterActive && !loading && !error ? (
            <span className="text-xs text-slate-500 dark:text-slate-400">
              Tìm thấy <strong className="text-slate-800 dark:text-slate-200">{totalFilteredCount}</strong> /{' '}
              {fullItems.length} ứng dụng
              {fullTruncated ? ' (đã đạt giới hạn tải tối đa)' : ''}
            </span>
          ) : null}
        </div>
      </div>

      {/* Content */}
      {loading ? (
        <LoadingState message="Đang tải danh sách ứng dụng..." />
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
              ? 'Không tìm thấy ứng dụng phù hợp'
              : 'Chưa có dữ liệu ứng dụng'
          }
          description={
            isClientFilterActive
              ? 'Không có ứng dụng nào khớp với từ khóa tìm kiếm hoặc bộ lọc hiện tại trên toàn bộ inventory đã đồng bộ.'
              : 'Android TV Agent chưa đồng bộ danh sách ứng dụng lên Backend cho thiết bị này.'
          }
          icon={<AppWindow className="h-6 w-6" />}
          action={
            isClientFilterActive ? (
              <button
                type="button"
                onClick={() => {
                  setSearchQuery('');
                  setTypeFilter('ALL');
                  setClientPage(0);
                }}
                className="rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
              >
                Xóa bộ lọc
              </button>
            ) : undefined
          }
        />
      ) : (
        <>
          <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xs dark:border-slate-800 dark:bg-slate-900">
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-left text-sm dark:divide-slate-800">
                <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:bg-slate-950/60 dark:text-slate-400">
                  <tr>
                    <th scope="col" className="px-5 py-3.5">
                      Ứng dụng
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Phiên bản
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Phân loại
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Trạng thái
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Hiện diện
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Cài đặt / Cập nhật
                    </th>
                    <th scope="col" className="px-5 py-3.5 text-right">
                      Chính sách
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                  {visibleItems.map((app) => {
                    const systemLabel =
                      app.isSystemApp === true
                        ? app.isUpdatedSystemApp === true
                          ? 'Hệ thống (đã cập nhật)'
                          : 'Hệ thống'
                        : app.isSystemApp === false
                          ? 'Người dùng'
                          : 'Không rõ';

                    const enabledLabel =
                      app.isEnabled === true
                        ? 'Đang bật'
                        : app.isEnabled === false
                          ? 'Đã tắt'
                          : 'Không rõ';

                    return (
                      <tr
                        key={app.packageName}
                        className="transition hover:bg-slate-50/70 dark:hover:bg-slate-800/40"
                      >
                        <td className="px-5 py-4">
                          <div className="font-semibold text-slate-900 dark:text-white">
                            {app.appName && app.appName.trim() !== '' ? app.appName : app.packageName}
                          </div>
                          <div className="mt-0.5 break-all font-mono text-xs text-slate-500 dark:text-slate-400">
                            {app.packageName}
                          </div>
                        </td>
                        <td className="px-5 py-4 text-xs text-slate-700 dark:text-slate-300">
                          <div>{app.versionName || 'Không rõ'}</div>
                          {app.versionCode !== null ? (
                            <div className="font-mono text-[11px] text-slate-500 dark:text-slate-400">
                              code: {app.versionCode}
                            </div>
                          ) : null}
                        </td>
                        <td className="px-5 py-4">
                          <span
                            className={`inline-flex rounded-full px-2.5 py-0.5 text-xs font-medium ${
                              app.isSystemApp === true
                                ? 'bg-slate-100 text-slate-700 dark:bg-slate-800 dark:text-slate-300'
                                : app.isSystemApp === false
                                  ? 'bg-indigo-50 text-indigo-700 dark:bg-indigo-950/60 dark:text-indigo-300'
                                  : 'bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-400'
                            }`}
                          >
                            {systemLabel}
                          </span>
                        </td>
                        <td className="px-5 py-4">
                          <span
                            className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ${
                              app.isEnabled === true
                                ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300'
                                : app.isEnabled === false
                                  ? 'bg-rose-50 text-rose-700 dark:bg-rose-950/60 dark:text-rose-300'
                                  : 'bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-400'
                            }`}
                          >
                            {enabledLabel}
                          </span>
                        </td>
                        <td className="px-5 py-4">
                          <span
                            className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ${
                              app.isPresent
                                ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300'
                                : 'bg-amber-50 text-amber-700 dark:bg-amber-950/60 dark:text-amber-300'
                            }`}
                          >
                            {app.isPresent ? 'Hiện diện' : 'Vắng mặt ở lần sync cuối'}
                          </span>
                        </td>
                        <td className="px-5 py-4 text-xs text-slate-600 dark:text-slate-300">
                          <div>Cài đặt: {formatDateTime(app.firstInstallAt)}</div>
                          <div className="mt-0.5 text-slate-500 dark:text-slate-400">
                            Cập nhật: {formatDateTime(app.lastUpdateAt)}
                          </div>
                        </td>
                        <td className="px-5 py-4 text-right">
                          {isProtectedPackage(app.packageName) ? (
                            <span
                              title="Ứng dụng thuộc danh sách hệ thống được bảo vệ phía Backend"
                              className="inline-flex rounded-full bg-amber-50 px-2.5 py-0.5 text-[11px] font-medium text-amber-700 dark:bg-amber-950/60 dark:text-amber-300"
                            >
                              Được bảo vệ
                            </span>
                          ) : !app.isPresent ? (
                            <span
                              title="Chỉ tạo chính sách cho ứng dụng hiện diện trong inventory mới nhất"
                              className="inline-flex rounded-full bg-slate-100 px-2.5 py-0.5 text-[11px] font-medium text-slate-500 dark:bg-slate-800 dark:text-slate-400"
                            >
                              Không đủ điều kiện
                            </span>
                          ) : selectedDeviceId !== null ? (
                            <Link
                              to={`/policies?deviceId=${selectedDeviceId}&createPackage=${encodeURIComponent(app.packageName)}`}
                              className="inline-flex items-center gap-1 rounded-lg border border-indigo-200 bg-white px-2.5 py-1.5 text-xs font-medium text-indigo-700 transition hover:bg-indigo-50 dark:border-indigo-900/60 dark:bg-slate-800 dark:text-indigo-300 dark:hover:bg-indigo-950/60"
                            >
                              <ShieldCheck className="h-3.5 w-3.5" />
                              Quản lý
                            </Link>
                          ) : null}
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
                {visibleItems.length} ứng dụng trên trang này
              </span>

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={handlePreviousPage}
                  disabled={!hasPrevious || loading}
                  className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
                >
                  <ChevronLeft className="h-4 w-4" />
                  Trước
                </button>
                <button
                  type="button"
                  onClick={handleNextPage}
                  disabled={!hasNext || loading}
                  className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
                >
                  Sau
                  <ChevronRight className="h-4 w-4" />
                </button>
              </div>
            </div>
          </div>

          <div className="flex items-start gap-2 rounded-xl border border-slate-200 bg-white px-4 py-3 text-xs text-slate-500 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-400">
            <Info className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" />
            <p>
              Trạng thái <strong>Vắng mặt ở lần sync cuối</strong> chỉ phản ánh ứng dụng không xuất
              hiện trong snapshot inventory gần nhất, không khẳng định ứng dụng đã bị gỡ cài đặt.
            </p>
          </div>
        </>
      )}
    </div>
  );
}
