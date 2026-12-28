import { CheckCircle2, Eye, KeyRound, RefreshCw, Trash2, Tv } from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { DeviceDetailsModal } from '../components/DeviceDetailsModal';
import { PairingModal } from '../components/PairingModal';
import { EmptyState, ErrorState, LoadingState } from '../components/StateFeedback';
import { getErrorMessage } from '../services/apiClient';
import { deviceService } from '../services/deviceService';
import type { DeviceProfile } from '../types/api';
import {
  isDeviceRecentlyConnected,
  RECENT_CONNECTION_THRESHOLD_SECONDS,
} from '../utils/deviceStatus';
import { formatDateTime, formatRelativeTime } from '../utils/formatters';

export function DevicesPage() {
  const [devices, setDevices] = useState<DeviceProfile[]>([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const [pairingModalOpen, setPairingModalOpen] = useState(false);
  const [detailDeviceId, setDetailDeviceId] = useState<number | null>(null);
  const [unpairTarget, setUnpairTarget] = useState<DeviceProfile | null>(null);
  const [unpairing, setUnpairing] = useState(false);
  const [unpairError, setUnpairError] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  const fetchDevices = useCallback(async (isRefresh = false) => {
    if (isRefresh) {
      setRefreshing(true);
    } else {
      setLoading(true);
    }
    setError(null);
    try {
      const list = await deviceService.listDevices();
      setDevices(list);
      setNowMs(Date.now());
    } catch (err) {
      setError(getErrorMessage(err));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    let active = true;
    deviceService
      .listDevices()
      .then((list) => {
        if (active) {
          setDevices(list);
          setError(null);
          setNowMs(Date.now());
        }
      })
      .catch((err) => {
        if (active) {
          setError(getErrorMessage(err));
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });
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

  const handleConfirmUnpair = async () => {
    if (!unpairTarget) {
      return;
    }
    setUnpairing(true);
    setUnpairError(null);
    try {
      await deviceService.unpairDevice(unpairTarget.id);
      const removedName = unpairTarget.deviceName;
      setDevices((prev) => prev.filter((item) => item.id !== unpairTarget.id));
      setUnpairTarget(null);
      setStatusMessage(`Đã hủy liên kết thiết bị "${removedName}".`);
    } catch (err) {
      setUnpairError(getErrorMessage(err));
    } finally {
      setUnpairing(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
        <div>
          <h2 className="text-xl font-bold text-slate-900 dark:text-white">
            Thiết bị Android TV
          </h2>
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Quản lý thiết bị đã liên kết, tạo mã ghép nối 6 chữ số hoặc hủy liên kết thiết bị.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={() => void fetchDevices(true)}
            disabled={loading || refreshing}
            className="inline-flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 shadow-xs transition hover:bg-slate-50 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
          >
            <RefreshCw className={`h-4 w-4 ${refreshing ? 'animate-spin' : ''}`} />
            Làm mới
          </button>

          <button
            type="button"
            onClick={() => setPairingModalOpen(true)}
            className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white shadow-xs transition hover:bg-indigo-700"
          >
            <KeyRound className="h-4 w-4" />
            Tạo mã ghép nối
          </button>
        </div>
      </div>

      {statusMessage ? (
        <div className="flex items-center justify-between gap-3 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800 dark:border-emerald-900/60 dark:bg-emerald-950/40 dark:text-emerald-300">
          <div className="flex items-center gap-2">
            <CheckCircle2 className="h-4 w-4 shrink-0" />
            <span>{statusMessage}</span>
          </div>
          <button
            type="button"
            onClick={() => setStatusMessage(null)}
            className="text-xs font-medium underline hover:no-underline"
          >
            Ẩn
          </button>
        </div>
      ) : null}

      {loading ? (
        <LoadingState message="Đang tải danh sách thiết bị..." />
      ) : error ? (
        <ErrorState message={error} onRetry={() => void fetchDevices(false)} />
      ) : devices.length === 0 ? (
        <EmptyState
          title="Chưa có thiết bị nào được liên kết"
          description="Nhấn “Tạo mã ghép nối” để nhận mã 6 chữ số (hiệu lực 5 phút) và nhập vào ứng dụng Android TV Agent."
          icon={<Tv className="h-6 w-6" />}
          action={
            <button
              type="button"
              onClick={() => setPairingModalOpen(true)}
              className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700"
            >
              <KeyRound className="h-4 w-4" />
              Tạo mã ghép nối
            </button>
          }
        />
      ) : (
        <>
          {/* Desktop table */}
          <div className="hidden overflow-hidden rounded-xl border border-slate-200 bg-white shadow-xs md:block dark:border-slate-800 dark:bg-slate-900">
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-left text-sm dark:divide-slate-800">
                <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:bg-slate-950/60 dark:text-slate-400">
                  <tr>
                    <th scope="col" className="px-5 py-3.5">
                      Tên thiết bị
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Agent ID
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Kết nối ({RECENT_CONNECTION_THRESHOLD_SECONDS}s)
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Kết nối gần nhất
                    </th>
                    <th scope="col" className="px-5 py-3.5">
                      Ghép nối lúc
                    </th>
                    <th scope="col" className="px-5 py-3.5 text-right">
                      Thao tác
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
                        <td className="px-5 py-4 text-right">
                          <div className="inline-flex items-center justify-end gap-2">
                            <button
                              type="button"
                              onClick={() => setDetailDeviceId(device.id)}
                              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
                            >
                              <Eye className="h-3.5 w-3.5" />
                              Chi tiết
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setUnpairError(null);
                                setUnpairTarget(device);
                              }}
                              className="inline-flex items-center gap-1.5 rounded-lg border border-rose-200 bg-rose-50 px-2.5 py-1.5 text-xs font-medium text-rose-700 transition hover:bg-rose-100 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300 dark:hover:bg-rose-950/70"
                            >
                              <Trash2 className="h-3.5 w-3.5" />
                              Hủy liên kết
                            </button>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>

          {/* Mobile cards */}
          <div className="grid grid-cols-1 gap-4 md:hidden">
            {devices.map((device) => {
              const recent = isDeviceRecentlyConnected(device.lastSeenAt, nowMs);
              return (
                <div
                  key={device.id}
                  className="rounded-xl border border-slate-200 bg-white p-4 shadow-xs dark:border-slate-800 dark:bg-slate-900"
                >
                  <div className="flex items-start justify-between gap-3">
                    <div>
                      <h3 className="font-semibold text-slate-900 dark:text-white">
                        {device.deviceName}
                      </h3>
                      <p className="text-xs text-slate-500 dark:text-slate-400">ID #{device.id}</p>
                    </div>
                    <span
                      className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ${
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
                  </div>

                  <dl className="mt-3 space-y-1.5 text-xs">
                    <div>
                      <dt className="text-slate-500 dark:text-slate-400">Agent ID:</dt>
                      <dd className="break-all font-mono text-slate-700 dark:text-slate-300">
                        {device.agentId}
                      </dd>
                    </div>
                    <div className="flex justify-between gap-2">
                      <dt className="text-slate-500 dark:text-slate-400">Kết nối gần nhất:</dt>
                      <dd className="text-right text-slate-800 dark:text-slate-200">
                        {formatRelativeTime(device.lastSeenAt, nowMs)} (
                        {formatDateTime(device.lastSeenAt)})
                      </dd>
                    </div>
                    <div className="flex justify-between gap-2">
                      <dt className="text-slate-500 dark:text-slate-400">Ghép nối lúc:</dt>
                      <dd className="text-slate-700 dark:text-slate-300">
                        {formatDateTime(device.pairedAt)}
                      </dd>
                    </div>
                  </dl>

                  <div className="mt-4 flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => setDetailDeviceId(device.id)}
                      className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200"
                    >
                      <Eye className="h-3.5 w-3.5" />
                      Chi tiết
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setUnpairError(null);
                        setUnpairTarget(device);
                      }}
                      className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-medium text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                      Hủy liên kết
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </>
      )}

      {pairingModalOpen ? (
        <PairingModal
          onClose={() => setPairingModalOpen(false)}
          onPairedRefresh={() => void fetchDevices(true)}
        />
      ) : null}

      {detailDeviceId !== null ? (
        <DeviceDetailsModal
          deviceId={detailDeviceId}
          onClose={() => setDetailDeviceId(null)}
        />
      ) : null}

      <ConfirmDialog
        open={unpairTarget !== null}
        title="Xác nhận hủy liên kết thiết bị"
        description={
          unpairTarget
            ? `Bạn có chắc chắn muốn hủy liên kết thiết bị "${unpairTarget.deviceName}" (#${unpairTarget.id})? Token xác thực của thiết bị sẽ bị thu hồi ngay lập tức và thiết bị cần ghép nối lại để đồng bộ dữ liệu.`
            : ''
        }
        confirmLabel="Hủy liên kết"
        cancelLabel="Giữ lại"
        isLoading={unpairing}
        errorMessage={unpairError}
        onConfirm={() => void handleConfirmUnpair()}
        onCancel={() => {
          if (!unpairing) {
            setUnpairTarget(null);
            setUnpairError(null);
          }
        }}
      />
    </div>
  );
}
