import { Loader2, Tv, X } from 'lucide-react';
import { useEffect, useState } from 'react';
import { getErrorMessage } from '../services/apiClient';
import { deviceService } from '../services/deviceService';
import type { DeviceProfile } from '../types/api';
import { isDeviceRecentlyConnected } from '../utils/deviceStatus';
import { formatDateTime, formatRelativeTime } from '../utils/formatters';

interface DeviceDetailsModalProps {
  deviceId: number;
  onClose: () => void;
}

export function DeviceDetailsModal({ deviceId, onClose }: DeviceDetailsModalProps) {
  const [device, setDevice] = useState<DeviceProfile | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    deviceService
      .getDevice(deviceId)
      .then((data) => {
        if (active) {
          setDevice(data);
          setError(null);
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
  }, [deviceId]);

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [onClose]);

  const recent = device ? isDeviceRecentlyConnected(device.lastSeenAt) : false;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 p-4 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-labelledby="device-detail-title"
    >
      <div className="w-full max-w-lg rounded-2xl border border-slate-200 bg-white p-6 shadow-xl dark:border-slate-800 dark:bg-slate-900">
        <div className="flex items-start justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-full bg-indigo-100 text-indigo-600 dark:bg-indigo-950 dark:text-indigo-400">
              <Tv className="h-5 w-5" />
            </div>
            <div>
              <h2
                id="device-detail-title"
                className="text-base font-semibold text-slate-900 dark:text-white"
              >
                Chi tiết thiết bị
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Thông tin liên kết từ Backend
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng chi tiết thiết bị"
            className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600 dark:hover:bg-slate-800 dark:hover:text-slate-300"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="mt-5">
          {loading ? (
            <div className="flex items-center justify-center py-10">
              <Loader2 className="h-6 w-6 animate-spin text-indigo-600 dark:text-indigo-400" />
            </div>
          ) : error ? (
            <div className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300">
              {error}
            </div>
          ) : device ? (
            <dl className="divide-y divide-slate-100 text-sm dark:divide-slate-800">
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">Tên thiết bị</dt>
                <dd className="font-semibold text-slate-900 dark:text-white">{device.deviceName}</dd>
              </div>
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">ID thiết bị</dt>
                <dd className="font-mono text-slate-800 dark:text-slate-200">#{device.id}</dd>
              </div>
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">Agent ID</dt>
                <dd className="break-all text-right font-mono text-xs text-slate-700 dark:text-slate-300">
                  {device.agentId}
                </dd>
              </div>
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">Trạng thái kết nối</dt>
                <dd>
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
                    {recent ? 'Kết nối gần đây (≤ 120s)' : 'Không kết nối gần đây'}
                  </span>
                </dd>
              </div>
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">Kết nối gần nhất</dt>
                <dd className="text-right text-slate-800 dark:text-slate-200">
                  <div>{formatDateTime(device.lastSeenAt)}</div>
                  <div className="text-xs text-slate-500 dark:text-slate-400">
                    {formatRelativeTime(device.lastSeenAt)}
                  </div>
                </dd>
              </div>
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">Thời điểm ghép nối</dt>
                <dd className="text-slate-700 dark:text-slate-300">
                  {formatDateTime(device.pairedAt)}
                </dd>
              </div>
              <div className="flex justify-between gap-4 py-2.5">
                <dt className="text-slate-500 dark:text-slate-400">Cập nhật gần nhất</dt>
                <dd className="text-slate-700 dark:text-slate-300">
                  {formatDateTime(device.updatedAt)}
                </dd>
              </div>
            </dl>
          ) : null}
        </div>

        <div className="mt-6 flex justify-end">
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg bg-slate-900 px-4 py-2 text-sm font-medium text-white transition hover:bg-slate-800 dark:bg-slate-700 dark:hover:bg-slate-600"
          >
            Đóng
          </button>
        </div>
      </div>
    </div>
  );
}
