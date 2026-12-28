import {
  Activity,
  AppWindow,
  ArrowRight,
  BarChart3,
  Info,
  RefreshCw,
  Server,
  ShieldAlert,
  ShieldCheck,
  Tv,
  Wifi,
  WifiOff,
} from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { EmptyState, ErrorState, LoadingState } from '../components/StateFeedback';
import { useAuth } from '../contexts/AuthContext';
import { getErrorMessage } from '../services/apiClient';
import { deviceService } from '../services/deviceService';
import { healthService, type BackendHealthResult } from '../services/healthService';
import type { DeviceProfile } from '../types/api';
import {
  isDeviceRecentlyConnected,
  RECENT_CONNECTION_THRESHOLD_SECONDS,
} from '../utils/deviceStatus';
import { formatDateTime, formatRelativeTime } from '../utils/formatters';

export function DashboardPage() {
  const { user } = useAuth();
  const [devices, setDevices] = useState<DeviceProfile[]>([]);
  const [health, setHealth] = useState<BackendHealthResult>({
    status: 'UNREACHABLE',
    detail: 'Đang kiểm tra trạng thái Backend...',
  });
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const loadDashboard = useCallback(async (isRefresh = false) => {
    if (isRefresh) {
      setRefreshing(true);
    } else {
      setLoading(true);
    }
    setError(null);

    const [healthResult, devicesResult] = await Promise.allSettled([
      healthService.checkHealth(),
      deviceService.listDevices(),
    ]);

    if (healthResult.status === 'fulfilled') {
      setHealth(healthResult.value);
    }

    if (devicesResult.status === 'fulfilled') {
      setDevices(devicesResult.value);
    } else {
      setError(getErrorMessage(devicesResult.reason));
    }

    setNowMs(Date.now());
    setLoading(false);
    setRefreshing(false);
  }, []);

  useEffect(() => {
    let active = true;
    Promise.allSettled([healthService.checkHealth(), deviceService.listDevices()]).then(
      ([healthResult, devicesResult]) => {
        if (!active) {
          return;
        }
        if (healthResult.status === 'fulfilled') {
          setHealth(healthResult.value);
        }
        if (devicesResult.status === 'fulfilled') {
          setDevices(devicesResult.value);
          setError(null);
        } else {
          setError(getErrorMessage(devicesResult.reason));
        }
        setNowMs(Date.now());
        setLoading(false);
      },
    );
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    const timer = window.setInterval(() => {
      setNowMs(Date.now());
    }, 15_000);
    return () => window.clearInterval(timer);
  }, []);

  const totalDevices = devices.length;
  const recentDevicesCount = devices.filter((device) =>
    isDeviceRecentlyConnected(device.lastSeenAt, nowMs),
  ).length;
  const staleDevicesCount = totalDevices - recentDevicesCount;

  const backendStatusBadge = (() => {
    if (health.status === 'UP') {
      return {
        label: 'Hoạt động (UP)',
        badgeClass: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300',
        dotClass: 'bg-emerald-500',
      };
    }
    if (health.status === 'DOWN') {
      return {
        label: 'Gián đoạn (DOWN)',
        badgeClass: 'bg-amber-50 text-amber-700 dark:bg-amber-950/60 dark:text-amber-300',
        dotClass: 'bg-amber-500',
      };
    }
    return {
      label: 'Mất kết nối',
      badgeClass: 'bg-rose-50 text-rose-700 dark:bg-rose-950/60 dark:text-rose-300',
      dotClass: 'bg-rose-500',
    };
  })();

  return (
    <div className="space-y-6">
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div>
          <h2 className="text-xl font-bold text-slate-900 dark:text-white">
            Xin chào, {user?.displayName ?? 'Phụ huynh'}
          </h2>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Tổng quan trạng thái các thiết bị Android TV đã liên kết với tài khoản của bạn.
          </p>
        </div>

        <button
          type="button"
          onClick={() => void loadDashboard(true)}
          disabled={loading || refreshing}
          className="inline-flex items-center justify-center gap-2 rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-xs transition hover:bg-slate-50 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
        >
          <RefreshCw className={`h-4 w-4 ${refreshing ? 'animate-spin' : ''}`} />
          Làm mới
        </button>
      </div>

      {/* Summary metric cards */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
              TV đã liên kết
            </span>
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-indigo-50 text-indigo-600 dark:bg-indigo-950/60 dark:text-indigo-400">
              <Tv className="h-4.5 w-4.5" />
            </div>
          </div>
          <p className="mt-3 text-3xl font-bold tabular-nums text-slate-900 dark:text-white">
            {loading ? '—' : totalDevices}
          </p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            Tổng số thiết bị đã liên kết
          </p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
              Kết nối gần đây
            </span>
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-emerald-50 text-emerald-600 dark:bg-emerald-950/60 dark:text-emerald-400">
              <Wifi className="h-4.5 w-4.5" />
            </div>
          </div>
          <p className="mt-3 text-3xl font-bold tabular-nums text-emerald-600 dark:text-emerald-400">
            {loading ? '—' : recentDevicesCount}
          </p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            Có tín hiệu trong {RECENT_CONNECTION_THRESHOLD_SECONDS} giây qua
          </p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
              Không kết nối gần đây
            </span>
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-400">
              <WifiOff className="h-4.5 w-4.5" />
            </div>
          </div>
          <p className="mt-3 text-3xl font-bold tabular-nums text-slate-900 dark:text-white">
            {loading ? '—' : staleDevicesCount}
          </p>
          <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
            Quá {RECENT_CONNECTION_THRESHOLD_SECONDS} giây hoặc chưa đồng bộ
          </p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
              Trạng thái Backend
            </span>
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300">
              <Server className="h-4.5 w-4.5" />
            </div>
          </div>
          <div className="mt-3">
            <span
              className={`inline-flex items-center gap-2 rounded-full px-3 py-1 text-xs font-semibold ${backendStatusBadge.badgeClass}`}
            >
              <span className={`h-2 w-2 rounded-full ${backendStatusBadge.dotClass}`} />
              {backendStatusBadge.label}
            </span>
          </div>
          <p className="mt-2 line-clamp-2 text-xs text-slate-500 dark:text-slate-400">
            {health.detail}
          </p>
        </div>
      </div>

      {/* Quick links to monitoring and policy pages */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Link
          to="/applications"
          className="group flex items-center justify-between rounded-xl border border-slate-200 bg-white p-4 shadow-xs transition hover:border-indigo-300 hover:bg-indigo-50/30 dark:border-slate-800 dark:bg-slate-900 dark:hover:border-indigo-800 dark:hover:bg-indigo-950/20"
        >
          <div className="flex items-center gap-3.5">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-indigo-50 text-indigo-600 dark:bg-indigo-950/60 dark:text-indigo-400">
              <AppWindow className="h-5 w-5" />
            </div>
            <div>
              <p className="text-sm font-semibold text-slate-900 dark:text-white">
                Ứng dụng
              </p>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Danh sách ứng dụng đã đồng bộ
              </p>
            </div>
          </div>
          <ArrowRight className="h-4 w-4 shrink-0 text-slate-400 transition group-hover:translate-x-0.5 group-hover:text-indigo-600 dark:group-hover:text-indigo-400" />
        </Link>

        <Link
          to="/usage"
          className="group flex items-center justify-between rounded-xl border border-slate-200 bg-white p-4 shadow-xs transition hover:border-emerald-300 hover:bg-emerald-50/30 dark:border-slate-800 dark:bg-slate-900 dark:hover:border-emerald-800 dark:hover:bg-emerald-950/20"
        >
          <div className="flex items-center gap-3.5">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-emerald-50 text-emerald-600 dark:bg-emerald-950/60 dark:text-emerald-400">
              <BarChart3 className="h-5 w-5" />
            </div>
            <div>
              <p className="text-sm font-semibold text-slate-900 dark:text-white">
                Thống kê sử dụng
              </p>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Thời gian sử dụng và biểu đồ
              </p>
            </div>
          </div>
          <ArrowRight className="h-4 w-4 shrink-0 text-slate-400 transition group-hover:translate-x-0.5 group-hover:text-emerald-600 dark:group-hover:text-emerald-400" />
        </Link>

        <Link
          to="/policies"
          className="group flex items-center justify-between rounded-xl border border-slate-200 bg-white p-4 shadow-xs transition hover:border-indigo-300 hover:bg-indigo-50/30 dark:border-slate-800 dark:bg-slate-900 dark:hover:border-indigo-800 dark:hover:bg-indigo-950/20"
        >
          <div className="flex items-center gap-3.5">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-violet-50 text-violet-600 dark:bg-violet-950/60 dark:text-violet-400">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <p className="text-sm font-semibold text-slate-900 dark:text-white">
                Chính sách
              </p>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Giới hạn thời gian và hạn chế
              </p>
            </div>
          </div>
          <ArrowRight className="h-4 w-4 shrink-0 text-slate-400 transition group-hover:translate-x-0.5 group-hover:text-violet-600 dark:group-hover:text-violet-400" />
        </Link>

        <Link
          to="/violations"
          className="group flex items-center justify-between rounded-xl border border-slate-200 bg-white p-4 shadow-xs transition hover:border-amber-300 hover:bg-amber-50/30 dark:border-slate-800 dark:bg-slate-900 dark:hover:border-amber-800 dark:hover:bg-amber-950/20"
        >
          <div className="flex items-center gap-3.5">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-amber-50 text-amber-600 dark:bg-amber-950/60 dark:text-amber-400">
              <ShieldAlert className="h-5 w-5" />
            </div>
            <div>
              <p className="text-sm font-semibold text-slate-900 dark:text-white">
                Vi phạm
              </p>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Nhật ký vi phạm chính sách
              </p>
            </div>
          </div>
          <ArrowRight className="h-4 w-4 shrink-0 text-slate-400 transition group-hover:translate-x-0.5 group-hover:text-amber-600 dark:group-hover:text-amber-400" />
        </Link>
      </div>

      {/* 120s threshold clarification */}
      <div className="flex items-start gap-2.5 rounded-xl border border-slate-200 bg-white px-4 py-3 text-xs text-slate-600 dark:border-slate-800 dark:bg-slate-900 dark:text-slate-300">
        <Info className="mt-0.5 h-4 w-4 shrink-0 text-indigo-600 dark:text-indigo-400" />
        <p>
          Trạng thái thiết bị được xác định dựa trên mốc thời gian kết nối gần nhất (
          <code className="rounded bg-slate-100 px-1 py-0.5 font-mono text-[11px] dark:bg-slate-800">
            lastSeenAt
          </code>
          ) trong ngưỡng {RECENT_CONNECTION_THRESHOLD_SECONDS} giây. Đây chỉ là dấu hiệu kết nối
          đồng bộ gần đây với máy chủ, <strong>không phải</strong> trạng thái bật hay tắt nguồn TV.
        </p>
      </div>

      {/* Devices list section */}
      <section className="space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Activity className="h-4.5 w-4.5 text-indigo-600 dark:text-indigo-400" />
            <h3 className="text-base font-semibold text-slate-900 dark:text-white">
              Danh sách thiết bị Android TV
            </h3>
          </div>
          <Link
            to="/devices"
            className="inline-flex items-center gap-1 text-sm font-medium text-indigo-600 hover:text-indigo-500 dark:text-indigo-400"
          >
            Quản lý thiết bị
            <ArrowRight className="h-4 w-4" />
          </Link>
        </div>

        {loading ? (
          <LoadingState message="Đang tải danh sách thiết bị..." />
        ) : error ? (
          <ErrorState message={error} onRetry={() => void loadDashboard(false)} />
        ) : devices.length === 0 ? (
          <EmptyState
            title="Chưa có Android TV nào được liên kết"
            description="Tạo mã ghép nối 6 chữ số trong mục Thiết bị để liên kết Android TV Agent đầu tiên."
            icon={<Tv className="h-6 w-6" />}
            action={
              <Link
                to="/devices"
                className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700"
              >
                Đi tới Quản lý thiết bị
                <ArrowRight className="h-4 w-4" />
              </Link>
            }
          />
        ) : (
          <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xs dark:border-slate-800 dark:bg-slate-900">
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-left text-sm dark:divide-slate-800">
                <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:bg-slate-950/60 dark:text-slate-400">
                  <tr>
                    <th scope="col" className="px-5 py-3.5">
                      Thiết bị
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Agent ID
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Trạng thái kết nối
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Kết nối gần nhất
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Thời điểm ghép nối
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                  {devices.map((device) => {
                    const recent = isDeviceRecentlyConnected(device.lastSeenAt, nowMs);
                    return (
                      <tr
                        key={device.id}
                        className="transition hover:bg-slate-50/70 dark:hover:bg-slate-800/40"
                      >
                        <td className="px-5 py-4">
                          <div className="font-semibold text-slate-900 dark:text-white">
                            {device.deviceName}
                          </div>
                          <div className="text-xs text-slate-500 dark:text-slate-400">
                            ID #{device.id}
                          </div>
                        </td>
                        <td className="px-5 py-4 font-mono text-xs text-slate-600 dark:text-slate-300">
                          {device.agentId}
                        </td>
                        <td className="px-5 py-4">
                          <span
                            className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-medium ${
                              recent
                                ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300'
                                : 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300'
                            }`}
                          >
                            <span
                              className={`h-1.5 w-1.5 rounded-full ${
                                recent ? 'bg-emerald-500' : 'bg-slate-400'
                              }`}
                            />
                            {recent ? 'Kết nối gần đây' : 'Không kết nối gần đây'}
                          </span>
                        </td>
                        <td className="px-5 py-4">
                          <div className="text-slate-800 dark:text-slate-200">
                            {formatRelativeTime(device.lastSeenAt, nowMs)}
                          </div>
                          <div className="text-xs text-slate-500 dark:text-slate-400">
                            {formatDateTime(device.lastSeenAt)}
                          </div>
                        </td>
                        <td className="px-5 py-4 text-slate-600 dark:text-slate-300">
                          {formatDateTime(device.pairedAt)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
