import {
  ArrowDownUp,
  BarChart3,
  Calendar,
  ChevronLeft,
  ChevronRight,
  Clock,
  Info,
  Layers,
  MousePointerClick,
  RefreshCw,
  Trophy,
  Tv,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { EmptyState, ErrorState, LoadingState } from '../components/StateFeedback';
import { useTheme } from '../contexts/ThemeContext';
import { useLinkedDevices } from '../hooks/useLinkedDevices';
import { getErrorMessage, isRequestCanceled } from '../services/apiClient';
import { monitoringService } from '../services/monitoringService';
import type { UsageResponse, UsageSummaryResponse } from '../types/api';
import {
  formatCalendarDate,
  formatDateTime,
  formatDurationMs,
  formatShortCalendarDate,
  getCalendarDaysBetween,
  shiftLocalIsoDate,
  toLocalIsoDate,
} from '../utils/formatters';

type DatePreset = 'TODAY' | 'LAST_7_DAYS' | 'CUSTOM';
type SortOption =
  | 'DURATION_DESC'
  | 'DURATION_ASC'
  | 'LAUNCHES_DESC'
  | 'LAUNCHES_ASC'
  | 'DATE_DESC'
  | 'DATE_ASC';

const TABLE_PAGE_SIZE = 20;

export function UsageStatisticsPage() {
  const { theme } = useTheme();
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

  const [summary, setSummary] = useState<UsageSummaryResponse | null>(null);
  const [usageRows, setUsageRows] = useState<UsageResponse[]>([]);
  const [usageTruncated, setUsageTruncated] = useState(false);

  const [sortBy, setSortBy] = useState<SortOption>('DURATION_DESC');
  const [tablePage, setTablePage] = useState(0);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);
  const requestIdRef = useRef(0);

  const rangeValidationError = useMemo(() => {
    const diff = getCalendarDaysBetween(fromDate, toDate);
    if (diff === null) {
      return 'Vui lòng chọn đầy đủ ngày bắt đầu và ngày kết thúc hợp lệ.';
    }
    if (diff < 0) {
      return 'Ngày bắt đầu không được sau ngày kết thúc.';
    }
    if (diff > 30) {
      return 'Khoảng thời gian thống kê tối đa 31 ngày (theo giới hạn Backend).';
    }
    return null;
  }, [fromDate, toDate]);

  const handlePresetChange = (nextPreset: DatePreset) => {
    setPreset(nextPreset);
    const now = new Date();
    const today = toLocalIsoDate(now);
    if (nextPreset === 'TODAY') {
      setFromDate(today);
      setToDate(today);
      setTablePage(0);
    } else if (nextPreset === 'LAST_7_DAYS') {
      setFromDate(shiftLocalIsoDate(now, -6));
      setToDate(today);
      setTablePage(0);
    }
  };

  const handleDeviceChange = useCallback(
    (nextId: number) => {
      setSummary(null);
      setUsageRows([]);
      setUsageTruncated(false);
      setTablePage(0);
      setError(null);
      setSelectedDeviceId(nextId);
    },
    [setSelectedDeviceId],
  );

  useEffect(() => {
    if (selectedDeviceId === null || rangeValidationError !== null) {
      return;
    }

    const controller = new AbortController();
    const currentRequestId = ++requestIdRef.current;

    const loadUsage = async () => {
      setLoading(true);
      setError(null);
      setSummary(null);
      setUsageRows([]);
      setUsageTruncated(false);

      try {
        const [summaryData, allUsage] = await Promise.all([
          monitoringService.getUsageSummary(
            selectedDeviceId,
            { from: fromDate, to: toDate },
            controller.signal,
          ),
          monitoringService.getAllUsage(
            selectedDeviceId,
            { from: fromDate, to: toDate },
            controller.signal,
          ),
        ]);

        if (requestIdRef.current !== currentRequestId) {
          return;
        }
        setSummary(summaryData);
        setUsageRows(allUsage.items);
        setUsageTruncated(allUsage.truncated);
        setTablePage(0);
      } catch (err) {
        if (requestIdRef.current !== currentRequestId || isRequestCanceled(err)) {
          return;
        }
        setSummary(null);
        setUsageRows([]);
        setError(getErrorMessage(err));
      } finally {
        if (requestIdRef.current === currentRequestId) {
          setLoading(false);
        }
      }
    };

    void loadUsage();

    return () => {
      controller.abort();
    };
  }, [fromDate, rangeValidationError, reloadNonce, selectedDeviceId, toDate]);

  const sortedRows = useMemo(() => {
    const copy = [...usageRows];
    copy.sort((a, b) => {
      switch (sortBy) {
        case 'DURATION_DESC':
          return (
            b.totalForegroundMillis - a.totalForegroundMillis ||
            b.usageDate.localeCompare(a.usageDate) ||
            a.packageName.localeCompare(b.packageName)
          );
        case 'DURATION_ASC':
          return (
            a.totalForegroundMillis - b.totalForegroundMillis ||
            a.usageDate.localeCompare(b.usageDate) ||
            a.packageName.localeCompare(b.packageName)
          );
        case 'LAUNCHES_DESC':
          return (
            b.launchCount - a.launchCount ||
            b.totalForegroundMillis - a.totalForegroundMillis ||
            a.packageName.localeCompare(b.packageName)
          );
        case 'LAUNCHES_ASC':
          return (
            a.launchCount - b.launchCount ||
            a.totalForegroundMillis - b.totalForegroundMillis ||
            a.packageName.localeCompare(b.packageName)
          );
        case 'DATE_DESC':
          return (
            b.usageDate.localeCompare(a.usageDate) ||
            b.totalForegroundMillis - a.totalForegroundMillis ||
            a.packageName.localeCompare(b.packageName)
          );
        case 'DATE_ASC':
          return (
            a.usageDate.localeCompare(b.usageDate) ||
            b.totalForegroundMillis - a.totalForegroundMillis ||
            a.packageName.localeCompare(b.packageName)
          );
      }
    });
    return copy;
  }, [sortBy, usageRows]);

  const totalTablePages = Math.max(1, Math.ceil(sortedRows.length / TABLE_PAGE_SIZE));
  const safeTablePage = Math.min(tablePage, totalTablePages - 1);
  const pagedRows = useMemo(() => {
    const start = safeTablePage * TABLE_PAGE_SIZE;
    return sortedRows.slice(start, start + TABLE_PAGE_SIZE);
  }, [safeTablePage, sortedRows]);

  // Chart 1: Top 5 apps by foreground duration from /usage/summary
  const topAppsChartData = useMemo(() => {
    if (!summary || summary.applications.length === 0) {
      return [];
    }
    return summary.applications.slice(0, 5).map((item) => {
      const label = item.appName && item.appName.trim() !== '' ? item.appName : item.packageName;
      return {
        name: label.length > 18 ? `${label.slice(0, 17)}…` : label,
        fullName: label,
        packageName: item.packageName,
        minutes: Number((item.totalForegroundMillis / 60_000).toFixed(2)),
        totalForegroundMillis: item.totalForegroundMillis,
        launchCount: item.launchCount,
      };
    });
  }, [summary]);

  // Chart 2: Daily total duration aggregated across all fetched /usage pages, preserving usageDate
  const dailyChartData = useMemo(() => {
    if (usageRows.length === 0) {
      return [];
    }
    const totalsByDate = new Map<string, { millis: number; launches: number }>();
    for (const row of usageRows) {
      const prev = totalsByDate.get(row.usageDate) ?? { millis: 0, launches: 0 };
      totalsByDate.set(row.usageDate, {
        millis: prev.millis + row.totalForegroundMillis,
        launches: prev.launches + row.launchCount,
      });
    }
    return Array.from(totalsByDate.entries())
      .sort(([dateA], [dateB]) => dateA.localeCompare(dateB))
      .map(([usageDate, totals]) => ({
        usageDate,
        dateLabel: formatShortCalendarDate(usageDate),
        minutes: Number((totals.millis / 60_000).toFixed(2)),
        totalForegroundMillis: totals.millis,
        launchCount: totals.launches,
      }));
  }, [usageRows]);

  const hasSyncedUsageData = Boolean(summary && summary.applications.length > 0);

  const usedAppsCount = useMemo(() => {
    if (!summary || summary.applications.length === 0) {
      return 0;
    }
    return summary.applications.filter(
      (app) => app.totalForegroundMillis > 0 || app.launchCount > 0,
    ).length;
  }, [summary]);

  const mostUsedApp = useMemo(() => {
    if (!summary || !summary.mostUsedPackageName) {
      return null;
    }
    return (
      summary.applications.find((app) => app.packageName === summary.mostUsedPackageName) ?? null
    );
  }, [summary]);

  const isDark = theme === 'dark';
  const gridColor = isDark ? '#1e293b' : '#e2e8f0';
  const tickColor = isDark ? '#94a3b8' : '#64748b';
  const tooltipStyle = {
    backgroundColor: isDark ? '#0f172a' : '#ffffff',
    borderColor: isDark ? '#334155' : '#e2e8f0',
    borderRadius: '0.75rem',
    color: isDark ? '#f8fafc' : '#0f172a',
    fontSize: '12px',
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
        description="Vui lòng ghép nối ít nhất một Android TV trong mục Thiết bị để theo dõi thống kê sử dụng."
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
            Thống kê sử dụng
          </h2>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Thời gian hiển thị trên màn hình và lượt mở ứng dụng được Android TV Agent ghi nhận theo
            ngày.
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

      {/* Filter bar */}
      <div className="rounded-xl border border-slate-200 bg-white p-4 shadow-xs dark:border-slate-800 dark:bg-slate-900">
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
          <div className="lg:col-span-4">
            <label
              htmlFor="usage-device-select"
              className="block text-xs font-medium text-slate-600 dark:text-slate-400"
            >
              Chọn Android TV
            </label>
            <select
              id="usage-device-select"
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

          <div className="lg:col-span-4">
            <span className="block text-xs font-medium text-slate-600 dark:text-slate-400">
              Khoảng thời gian
            </span>
            <div className="mt-1.5 grid grid-cols-3 rounded-lg border border-slate-200 bg-slate-50 p-0.5 dark:border-slate-700 dark:bg-slate-950">
              {(
                [
                  { value: 'TODAY', label: 'Hôm nay' },
                  { value: 'LAST_7_DAYS', label: '7 ngày qua' },
                  { value: 'CUSTOM', label: 'Tùy chỉnh' },
                ] as const
              ).map((option) => (
                <button
                  key={option.value}
                  type="button"
                  onClick={() => handlePresetChange(option.value)}
                  className={`rounded-md px-2 py-1.5 text-xs font-medium transition ${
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

          <div className="grid grid-cols-2 gap-3 lg:col-span-4">
            <div>
              <label
                htmlFor="usage-from-date"
                className="block text-xs font-medium text-slate-600 dark:text-slate-400"
              >
                Từ ngày
              </label>
              <input
                id="usage-from-date"
                type="date"
                value={fromDate}
                max={toDate || undefined}
                onChange={(e) => {
                  setPreset('CUSTOM');
                  setFromDate(e.target.value);
                }}
                className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
              />
            </div>

            <div>
              <label
                htmlFor="usage-to-date"
                className="block text-xs font-medium text-slate-600 dark:text-slate-400"
              >
                Đến ngày
              </label>
              <input
                id="usage-to-date"
                type="date"
                value={toDate}
                min={fromDate || undefined}
                onChange={(e) => {
                  setPreset('CUSTOM');
                  setToDate(e.target.value);
                }}
                className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 dark:border-slate-700 dark:bg-slate-950 dark:text-white"
              />
            </div>
          </div>
        </div>

        {rangeValidationError ? (
          <div className="mt-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-medium text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-300">
            {rangeValidationError}
          </div>
        ) : null}
      </div>

      {/* Main Content */}
      {rangeValidationError ? null : loading ? (
        <LoadingState message="Đang tải dữ liệu thống kê sử dụng..." />
      ) : error ? (
        <ErrorState
          message={error}
          onRetry={() => {
            void reloadDevices();
            setReloadNonce((n) => n + 1);
          }}
        />
      ) : (
        <>
          {/* Summary cards (always calculated accurately from /usage/summary) */}
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
                  Tổng thời gian sử dụng
                </span>
                <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-indigo-50 text-indigo-600 dark:bg-indigo-950/60 dark:text-indigo-400">
                  <Clock className="h-4.5 w-4.5" />
                </div>
              </div>
              <p className="mt-3 text-xl font-bold tabular-nums text-slate-900 dark:text-white">
                {hasSyncedUsageData && summary
                  ? formatDurationMs(summary.totalObservedForegroundMillis)
                  : 'Chưa có dữ liệu'}
              </p>
              <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
                {hasSyncedUsageData
                  ? `${formatCalendarDate(fromDate)} – ${formatCalendarDate(toDate)}`
                  : 'Chưa có bản ghi đồng bộ trong khoảng ngày'}
              </p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
                  Tổng số lượt mở
                </span>
                <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-emerald-50 text-emerald-600 dark:bg-emerald-950/60 dark:text-emerald-400">
                  <MousePointerClick className="h-4.5 w-4.5" />
                </div>
              </div>
              <p className="mt-3 text-2xl font-bold tabular-nums text-slate-900 dark:text-white">
                {hasSyncedUsageData && summary
                  ? summary.totalObservedLaunchCount.toLocaleString('vi-VN')
                  : 'Chưa có dữ liệu'}
              </p>
              <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
                Tổng lượt mở ứng dụng quan sát được
              </p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
                  Ứng dụng được dùng
                </span>
                <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-sky-50 text-sky-600 dark:bg-sky-950/60 dark:text-sky-400">
                  <Layers className="h-4.5 w-4.5" />
                </div>
              </div>
              <p className="mt-3 text-2xl font-bold tabular-nums text-slate-900 dark:text-white">
                {hasSyncedUsageData ? usedAppsCount : 'Chưa có dữ liệu'}
              </p>
              <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
                Số ứng dụng có phát sinh sử dụng
              </p>
            </div>

            <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
                  Dùng nhiều nhất
                </span>
                <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-amber-50 text-amber-600 dark:bg-amber-950/60 dark:text-amber-400">
                  <Trophy className="h-4.5 w-4.5" />
                </div>
              </div>
              <p className="mt-3 truncate text-lg font-bold text-slate-900 dark:text-white">
                {mostUsedApp ? mostUsedApp.appName : 'Chưa có dữ liệu'}
              </p>
              <p className="mt-1 truncate text-xs text-slate-500 dark:text-slate-400">
                {mostUsedApp
                  ? `${formatDurationMs(mostUsedApp.totalForegroundMillis)} · ${mostUsedApp.launchCount} lượt`
                  : 'Chưa xác định ứng dụng nổi bật'}
              </p>
            </div>
          </div>

          {/* Pairing baseline note */}
          <div className="flex items-start gap-2.5 rounded-xl border border-slate-200 bg-white px-4 py-3 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300">
            <Info className="mt-0.5 h-4 w-4 shrink-0 text-indigo-600 dark:text-indigo-400" />
            <p>
              Số liệu là tổng lũy kế quan sát được từ các phiên giám sát sau thời điểm ghép nối; cột{' '}
              <strong>Ngày sử dụng</strong> giữ nguyên theo lịch địa phương của Android TV Agent.
              {usageTruncated
                ? ' Lưu ý: Dữ liệu quá lớn, danh sách chi tiết và biểu đồ theo ngày chỉ hiển thị 5.000 dòng đầu tiên.'
                : ''}
            </p>
          </div>

          {/* Charts */}
          {!hasSyncedUsageData && usageRows.length === 0 ? (
            <EmptyState
              title="Chưa có dữ liệu thống kê sử dụng"
              description={`Không có bản ghi sử dụng nào từ ${formatCalendarDate(fromDate)} đến ${formatCalendarDate(toDate)} cho thiết bị này.`}
              icon={<BarChart3 className="h-6 w-6" />}
            />
          ) : (
            <>
              <div className="grid grid-cols-1 gap-6 xl:grid-cols-2">
                {/* Bar Chart: Top 5 Apps */}
                <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
                  <div className="mb-4 flex items-center justify-between">
                    <div>
                      <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                        Top 5 ứng dụng sử dụng nhiều nhất
                      </h3>
                      <p className="text-xs text-slate-500 dark:text-slate-400">
                        Đơn vị trục: phút (chi tiết hiển thị giờ/phút/giây)
                      </p>
                    </div>
                  </div>

                  {topAppsChartData.length === 0 ? (
                    <EmptyState
                      title="Chưa có dữ liệu biểu đồ"
                      description="Chưa có ứng dụng nào được ghi nhận trong khoảng thời gian đã chọn."
                    />
                  ) : (
                    <div className="h-72 w-full">
                      <ResponsiveContainer width="100%" height="100%">
                        <BarChart
                          data={topAppsChartData}
                          margin={{ top: 8, right: 16, left: 0, bottom: 20 }}
                        >
                          <CartesianGrid strokeDasharray="3 3" stroke={gridColor} vertical={false} />
                          <XAxis
                            dataKey="name"
                            tick={{ fill: tickColor, fontSize: 11 }}
                            axisLine={{ stroke: gridColor }}
                            tickLine={false}
                            interval={0}
                            angle={-12}
                            textAnchor="end"
                            height={48}
                          />
                          <YAxis
                            tick={{ fill: tickColor, fontSize: 11 }}
                            axisLine={false}
                            tickLine={false}
                            unit="p"
                          />
                          <Tooltip
                            contentStyle={tooltipStyle}
                            formatter={(_value, _name, item) => {
                              const payload = item?.payload as
                                | { totalForegroundMillis: number; launchCount: number }
                                | undefined;
                              if (!payload) {
                                return ['0 giây', 'Thời gian'];
                              }
                              return [
                                `${formatDurationMs(payload.totalForegroundMillis)} (${payload.launchCount} lượt)`,
                                'Sử dụng',
                              ];
                            }}
                            labelFormatter={(_label, payload) => {
                              const first = payload?.[0]?.payload as
                                | { fullName?: string; packageName?: string }
                                | undefined;
                              return first?.fullName
                                ? `${first.fullName} (${first.packageName ?? ''})`
                                : '';
                            }}
                          />
                          <Bar
                            dataKey="minutes"
                            fill="#4f46e5"
                            radius={[6, 6, 0, 0]}
                            maxBarSize={48}
                          />
                        </BarChart>
                      </ResponsiveContainer>
                    </div>
                  )}
                </div>

                {/* Area Chart: Daily Usage */}
                <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
                  <div className="mb-4 flex items-center justify-between">
                    <div>
                      <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                        Tổng thời gian sử dụng theo ngày
                      </h3>
                      <p className="text-xs text-slate-500 dark:text-slate-400">
                        Theo từng ngày lịch của Agent (chỉ hiển thị ngày có bản ghi)
                      </p>
                    </div>
                    <Calendar className="h-4.5 w-4.5 text-slate-400" />
                  </div>

                  {dailyChartData.length === 0 ? (
                    <EmptyState
                      title="Chưa có dữ liệu theo ngày"
                      description="Không có bản ghi sử dụng nào theo ngày trong khoảng đã chọn."
                    />
                  ) : (
                    <div className="h-72 w-full">
                      <ResponsiveContainer width="100%" height="100%">
                        <AreaChart
                          data={dailyChartData}
                          margin={{ top: 8, right: 16, left: 0, bottom: 8 }}
                        >
                          <defs>
                            <linearGradient id="dailyUsageGradient" x1="0" y1="0" x2="0" y2="1">
                              <stop offset="5%" stopColor="#10b981" stopOpacity={0.35} />
                              <stop offset="95%" stopColor="#10b981" stopOpacity={0.02} />
                            </linearGradient>
                          </defs>
                          <CartesianGrid strokeDasharray="3 3" stroke={gridColor} vertical={false} />
                          <XAxis
                            dataKey="dateLabel"
                            tick={{ fill: tickColor, fontSize: 11 }}
                            axisLine={{ stroke: gridColor }}
                            tickLine={false}
                          />
                          <YAxis
                            tick={{ fill: tickColor, fontSize: 11 }}
                            axisLine={false}
                            tickLine={false}
                            unit="p"
                          />
                          <Tooltip
                            contentStyle={tooltipStyle}
                            formatter={(_value, _name, item) => {
                              const payload = item?.payload as
                                | { totalForegroundMillis: number; launchCount: number }
                                | undefined;
                              if (!payload) {
                                return ['0 giây', 'Tổng thời gian'];
                              }
                              return [
                                `${formatDurationMs(payload.totalForegroundMillis)} (${payload.launchCount} lượt)`,
                                'Tổng sử dụng',
                              ];
                            }}
                            labelFormatter={(_label, payload) => {
                              const first = payload?.[0]?.payload as
                                | { usageDate?: string }
                                | undefined;
                              return first?.usageDate
                                ? `Ngày ${formatCalendarDate(first.usageDate)}`
                                : '';
                            }}
                          />
                          <Area
                            type="monotone"
                            dataKey="minutes"
                            stroke="#10b981"
                            strokeWidth={2.5}
                            fill="url(#dailyUsageGradient)"
                            dot={{ r: 3.5, fill: '#10b981' }}
                            activeDot={{ r: 5 }}
                          />
                        </AreaChart>
                      </ResponsiveContainer>
                    </div>
                  )}
                </div>
              </div>

              {/* Usage table */}
              <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xs dark:border-slate-800 dark:bg-slate-900">
                <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-5 py-4 dark:border-slate-800">
                  <div>
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                      Chi tiết sử dụng theo ứng dụng & ngày
                    </h3>
                    <p className="text-xs text-slate-500 dark:text-slate-400">
                      Tổng cộng {sortedRows.length} bản ghi trong khoảng ngày đã chọn
                    </p>
                  </div>

                  <div className="flex items-center gap-2">
                    <ArrowDownUp className="h-4 w-4 text-slate-400" />
                    <label htmlFor="usage-sort-select" className="sr-only">
                      Sắp xếp theo
                    </label>
                    <select
                      id="usage-sort-select"
                      value={sortBy}
                      onChange={(e) => {
                        setSortBy(e.target.value as SortOption);
                        setTablePage(0);
                      }}
                      className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 focus:border-indigo-500 focus:outline-none dark:border-slate-700 dark:bg-slate-950 dark:text-slate-200"
                    >
                      <option value="DURATION_DESC">Thời gian sử dụng: Cao → Thấp</option>
                      <option value="DURATION_ASC">Thời gian sử dụng: Thấp → Cao</option>
                      <option value="LAUNCHES_DESC">Số lượt mở: Nhiều → Ít</option>
                      <option value="LAUNCHES_ASC">Số lượt mở: Ít → Nhiều</option>
                      <option value="DATE_DESC">Ngày sử dụng: Mới → Cũ</option>
                      <option value="DATE_ASC">Ngày sử dụng: Cũ → Mới</option>
                    </select>
                  </div>
                </div>

                <div className="overflow-x-auto">
                  <table className="min-w-full divide-y divide-slate-200 text-left text-sm dark:divide-slate-800">
                    <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:bg-slate-950/60 dark:text-slate-400">
                      <tr>
                        <th scope="col" className="px-5 py-3.5">
                          Ứng dụng
                        </th>
                        <th scope="col" className="px-5 py-3.5">
                          Ngày sử dụng
                        </th>
                        <th scope="col" className="px-5 py-3.5">
                          Thời gian sử dụng
                        </th>
                        <th scope="col" className="px-5 py-3.5">
                          Số lượt mở
                        </th>
                        <th scope="col" className="px-5 py-3.5">
                          Sử dụng gần nhất
                        </th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                      {pagedRows.map((row) => (
                        <tr
                          key={`${row.packageName}-${row.usageDate}`}
                          className="transition hover:bg-slate-50/70 dark:hover:bg-slate-800/40"
                        >
                          <td className="px-5 py-4">
                            <div className="font-semibold text-slate-900 dark:text-white">
                              {row.appName}
                            </div>
                            <div className="mt-0.5 break-all font-mono text-xs text-slate-500 dark:text-slate-400">
                              {row.packageName}
                            </div>
                          </td>
                          <td className="px-5 py-4 font-mono text-xs text-slate-700 dark:text-slate-300">
                            {formatCalendarDate(row.usageDate)}
                          </td>
                          <td className="px-5 py-4 font-medium tabular-nums text-slate-900 dark:text-white">
                            {formatDurationMs(row.totalForegroundMillis)}
                          </td>
                          <td className="px-5 py-4 tabular-nums text-slate-700 dark:text-slate-300">
                            {row.launchCount.toLocaleString('vi-VN')}
                          </td>
                          <td className="px-5 py-4 text-xs text-slate-600 dark:text-slate-300">
                            {row.lastUsedAt ? formatDateTime(row.lastUsedAt) : 'Chưa có dữ liệu'}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>

                {/* Pagination footer */}
                <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-200 bg-slate-50/70 px-5 py-3 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-950/40 dark:text-slate-400">
                  <span>
                    Trang{' '}
                    <strong className="text-slate-900 dark:text-white">{safeTablePage + 1}</strong> /{' '}
                    {totalTablePages} · Hiển thị {pagedRows.length} / {sortedRows.length} bản ghi
                  </span>

                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => setTablePage((p) => Math.max(0, p - 1))}
                      disabled={safeTablePage === 0}
                      className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
                    >
                      <ChevronLeft className="h-4 w-4" />
                      Trước
                    </button>
                    <button
                      type="button"
                      onClick={() => setTablePage((p) => Math.min(totalTablePages - 1, p + 1))}
                      disabled={safeTablePage + 1 >= totalTablePages}
                      className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
                    >
                      Sau
                      <ChevronRight className="h-4 w-4" />
                    </button>
                  </div>
                </div>
              </div>
            </>
          )}
        </>
      )}
    </div>
  );
}
