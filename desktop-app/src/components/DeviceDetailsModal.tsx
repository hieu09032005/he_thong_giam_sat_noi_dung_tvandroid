import { Cpu, HardDrive, Info, Loader2, Monitor, Smartphone, Tv, X } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { getErrorMessage, isRequestCanceled } from '../services/apiClient';
import { deviceService } from '../services/deviceService';
import { monitoringService } from '../services/monitoringService';
import type { DeviceInfoResponse, DeviceProfile } from '../types/api';
import { isDeviceRecentlyConnected } from '../utils/deviceStatus';
import { formatBytes, formatDateTime, formatRelativeTime } from '../utils/formatters';

interface DeviceDetailsModalProps {
  deviceId: number;
  onClose: () => void;
}

function displayText(value: string | number | null | undefined, suffix = ''): string {
  if (value === null || value === undefined || value === '') {
    return 'Chưa có dữ liệu';
  }
  return `${value}${suffix}`;
}

export function DeviceDetailsModal({ deviceId, onClose }: DeviceDetailsModalProps) {
  const [device, setDevice] = useState<DeviceProfile | null>(null);
  const [info, setInfo] = useState<DeviceInfoResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    let active = true;

    Promise.all([
      deviceService.getDevice(deviceId),
      monitoringService.getDeviceInfo(deviceId, controller.signal),
    ])
      .then(([deviceData, infoData]) => {
        if (active) {
          setDevice(deviceData);
          setInfo(infoData);
          setError(null);
        }
      })
      .catch((err) => {
        if (active && !isRequestCanceled(err)) {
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
      controller.abort();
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

  const hasSyncedHardwareInfo = Boolean(
    info &&
      (info.deviceInfoUpdatedAt !== null ||
        info.manufacturer !== null ||
        info.brand !== null ||
        info.model !== null ||
        info.androidVersion !== null ||
        info.sdkInt !== null ||
        info.totalRamBytes !== null ||
        info.totalStorageBytes !== null),
  );

  const ramSummary = (() => {
    if (!info || (info.totalRamBytes === null && info.availableRamBytes === null)) {
      return 'Chưa có dữ liệu';
    }
    if (info.availableRamBytes !== null && info.totalRamBytes !== null) {
      return `Còn trống ${formatBytes(info.availableRamBytes)} / ${formatBytes(info.totalRamBytes)}`;
    }
    return formatBytes(info.totalRamBytes ?? info.availableRamBytes);
  })();

  const storageSummary = (() => {
    if (!info || (info.totalStorageBytes === null && info.availableStorageBytes === null)) {
      return 'Chưa có dữ liệu';
    }
    if (info.availableStorageBytes !== null && info.totalStorageBytes !== null) {
      return `Còn trống ${formatBytes(info.availableStorageBytes)} / ${formatBytes(info.totalStorageBytes)}`;
    }
    return formatBytes(info.totalStorageBytes ?? info.availableStorageBytes);
  })();

  const resolutionSummary =
    info && info.screenWidth !== null && info.screenHeight !== null
      ? `${info.screenWidth} × ${info.screenHeight} px`
      : 'Chưa có dữ liệu';

  const tvModeSummary =
    info?.isTelevisionMode === true
      ? 'Có (Android TV Mode)'
      : info?.isTelevisionMode === false
        ? 'Không'
        : 'Chưa có dữ liệu';

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 p-4 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-labelledby="device-detail-title"
    >
      <div className="flex max-h-[90vh] w-full max-w-2xl flex-col rounded-2xl border border-slate-200 bg-white shadow-xl dark:border-slate-800 dark:bg-slate-900">
        <div className="flex items-start justify-between gap-4 border-b border-slate-100 px-6 py-4 dark:border-slate-800">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-full bg-indigo-100 text-indigo-600 dark:bg-indigo-950 dark:text-indigo-400">
              <Tv className="h-5 w-5" />
            </div>
            <div>
              <h2
                id="device-detail-title"
                className="text-base font-semibold text-slate-900 dark:text-white"
              >
                {device?.deviceName ?? 'Chi tiết thiết bị'}
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Thông tin liên kết và cấu hình phần cứng Android TV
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

        <div className="flex-1 overflow-y-auto px-6 py-5">
          {loading ? (
            <div className="flex items-center justify-center py-12">
              <Loader2 className="h-6 w-6 animate-spin text-indigo-600 dark:text-indigo-400" />
            </div>
          ) : error ? (
            <div className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300">
              {error}
            </div>
          ) : device && info ? (
            <div className="space-y-6">
              {/* Association info */}
              <section>
                <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                  Thông tin liên kết
                </h3>
                <dl className="mt-2 divide-y divide-slate-100 rounded-xl border border-slate-200 px-4 text-sm dark:divide-slate-800 dark:border-slate-800">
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
                </dl>
              </section>

              {/* Device Info from /api/v1/devices/{id}/info */}
              <section>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                    Thông tin phần cứng & hệ điều hành
                  </h3>
                  {info.deviceInfoUpdatedAt ? (
                    <span className="text-xs text-slate-500 dark:text-slate-400">
                      Đồng bộ lúc: {formatDateTime(info.deviceInfoUpdatedAt)}
                    </span>
                  ) : null}
                </div>

                {!hasSyncedHardwareInfo ? (
                  <div className="mt-2 flex items-start gap-2.5 rounded-xl border border-dashed border-slate-300 bg-slate-50 p-4 text-sm text-slate-600 dark:border-slate-700 dark:bg-slate-950/50 dark:text-slate-300">
                    <Info className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" />
                    <div>
                      <p className="font-medium text-slate-800 dark:text-slate-200">
                        Chưa có dữ liệu cấu hình thiết bị
                      </p>
                      <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
                        Android TV Agent chưa thực hiện lần đồng bộ thông tin thiết bị đầu tiên lên
                        Backend.
                      </p>
                    </div>
                  </div>
                ) : (
                  <div className="mt-2 grid grid-cols-1 gap-3 sm:grid-cols-2">
                    <div className="rounded-xl border border-slate-200 p-3.5 dark:border-slate-800">
                      <div className="flex items-center gap-2 text-xs font-medium text-slate-500 dark:text-slate-400">
                        <Smartphone className="h-3.5 w-3.5" />
                        <span>Phần cứng & Hệ điều hành</span>
                      </div>
                      <dl className="mt-2.5 space-y-1.5 text-xs">
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Nhà sản xuất:</dt>
                          <dd className="font-medium text-slate-900 dark:text-white">
                            {displayText(info.manufacturer)}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Thương hiệu:</dt>
                          <dd className="font-medium text-slate-900 dark:text-white">
                            {displayText(info.brand)}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Model:</dt>
                          <dd className="font-medium text-slate-900 dark:text-white">
                            {displayText(info.model)}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Tên mã thiết bị:</dt>
                          <dd className="font-mono text-slate-800 dark:text-slate-200">
                            {displayText(info.deviceCodeName)}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Phiên bản Android:</dt>
                          <dd className="font-medium text-slate-900 dark:text-white">
                            {displayText(info.androidVersion)}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">SDK API Level:</dt>
                          <dd className="font-mono text-slate-800 dark:text-slate-200">
                            {displayText(info.sdkInt)}
                          </dd>
                        </div>
                      </dl>
                    </div>

                    <div className="rounded-xl border border-slate-200 p-3.5 dark:border-slate-800">
                      <div className="flex items-center gap-2 text-xs font-medium text-slate-500 dark:text-slate-400">
                        <Cpu className="h-3.5 w-3.5" />
                        <span>CPU, Bộ nhớ & Màn hình</span>
                      </div>
                      <dl className="mt-2.5 space-y-1.5 text-xs">
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Kiến trúc CPU:</dt>
                          <dd className="text-right font-mono text-slate-800 dark:text-slate-200">
                            {info.supportedAbis.length > 0
                              ? info.supportedAbis.join(', ')
                              : 'Chưa có dữ liệu'}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Số nhân xử lý:</dt>
                          <dd className="font-mono text-slate-800 dark:text-slate-200">
                            {displayText(info.availableProcessors, ' nhân')}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="flex items-center gap-1 text-slate-500 dark:text-slate-400">
                            RAM:
                          </dt>
                          <dd className="text-right font-medium text-slate-900 dark:text-white">
                            {ramSummary}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="flex items-center gap-1 text-slate-500 dark:text-slate-400">
                            <HardDrive className="h-3 w-3" />
                            Lưu trữ:
                          </dt>
                          <dd className="text-right font-medium text-slate-900 dark:text-white">
                            {storageSummary}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="flex items-center gap-1 text-slate-500 dark:text-slate-400">
                            <Monitor className="h-3 w-3" />
                            Độ phân giải:
                          </dt>
                          <dd className="font-mono text-slate-800 dark:text-slate-200">
                            {resolutionSummary}
                          </dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt className="text-slate-500 dark:text-slate-400">Chế độ TV:</dt>
                          <dd className="font-medium text-slate-900 dark:text-white">
                            {tvModeSummary}
                          </dd>
                        </div>
                      </dl>
                    </div>
                  </div>
                )}
              </section>
            </div>
          ) : null}
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 px-6 py-4 dark:border-slate-800">
          <div className="flex flex-wrap items-center gap-2">
            <Link
              to={`/applications?deviceId=${deviceId}`}
              onClick={onClose}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              Xem ứng dụng
            </Link>
            <Link
              to={`/usage?deviceId=${deviceId}`}
              onClick={onClose}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              Thống kê sử dụng
            </Link>
            <Link
              to={`/policies?deviceId=${deviceId}`}
              onClick={onClose}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              Chính sách
            </Link>
            <Link
              to={`/violations?deviceId=${deviceId}`}
              onClick={onClose}
              className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              Vi phạm
            </Link>
          </div>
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
