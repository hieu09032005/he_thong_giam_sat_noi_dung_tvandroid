import { Check, Clock, Copy, KeyRound, Loader2, RefreshCw, X } from 'lucide-react';
import { useEffect, useState } from 'react';
import { getErrorMessage } from '../services/apiClient';
import { deviceService } from '../services/deviceService';
import type { PairingCodeResponse } from '../types/api';
import { formatCountdownSeconds, formatDateTime } from '../utils/formatters';

interface PairingModalProps {
  onClose: () => void;
  onPairedRefresh?: () => void;
}

export function PairingModal({ onClose, onPairedRefresh }: PairingModalProps) {
  const [pairing, setPairing] = useState<PairingCodeResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const requestNewCode = async () => {
    setLoading(true);
    setError(null);
    setCopied(false);
    try {
      const response = await deviceService.createPairingCode();
      setPairing(response);
      setNowMs(Date.now());
    } catch (err) {
      setError(getErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let active = true;
    deviceService
      .createPairingCode()
      .then((response) => {
        if (active) {
          setPairing(response);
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
    if (!pairing) {
      return;
    }
    const interval = window.setInterval(() => {
      setNowMs(Date.now());
    }, 1000);
    return () => window.clearInterval(interval);
  }, [pairing]);

  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [onClose]);

  const remainingSeconds = (() => {
    if (!pairing) {
      return 0;
    }
    const expiresMs = Date.parse(pairing.expiresAt);
    if (Number.isNaN(expiresMs)) {
      return 0;
    }
    return Math.max(0, Math.ceil((expiresMs - nowMs) / 1000));
  })();

  const isExpired = Boolean(pairing) && remainingSeconds <= 0;

  const handleCopy = async () => {
    if (!pairing?.pairingCode) {
      return;
    }
    try {
      await navigator.clipboard.writeText(pairing.pairingCode);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      // Clipboard API may be blocked in non-HTTPS contexts; ignore silently.
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 p-4 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-labelledby="pairing-modal-title"
    >
      <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl dark:border-slate-800 dark:bg-slate-900">
        <div className="flex items-start justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-full bg-indigo-100 text-indigo-600 dark:bg-indigo-950 dark:text-indigo-400">
              <KeyRound className="h-5 w-5" />
            </div>
            <div>
              <h2
                id="pairing-modal-title"
                className="text-base font-semibold text-slate-900 dark:text-white"
              >
                Mã ghép nối Android TV
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Mã có hiệu lực 5 phút và chỉ dùng một lần
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng hộp thoại ghép nối"
            className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600 dark:hover:bg-slate-800 dark:hover:text-slate-300"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="mt-5">
          {loading ? (
            <div className="flex flex-col items-center justify-center rounded-xl border border-slate-200 bg-slate-50 py-10 dark:border-slate-800 dark:bg-slate-950/50">
              <Loader2 className="h-7 w-7 animate-spin text-indigo-600 dark:text-indigo-400" />
              <p className="mt-2.5 text-sm text-slate-600 dark:text-slate-300">
                Đang tạo mã ghép nối 6 chữ số...
              </p>
            </div>
          ) : error ? (
            <div className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-300">
              <p className="font-medium">Không thể tạo mã ghép nối</p>
              <p className="mt-1 text-xs">{error}</p>
            </div>
          ) : pairing ? (
            <div className="rounded-xl border border-slate-200 bg-slate-50 p-5 text-center dark:border-slate-800 dark:bg-slate-950/50">
              <p className="text-xs font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">
                Nhập mã này trên ứng dụng Android TV Agent
              </p>

              <div className="mt-3 flex items-center justify-center gap-3">
                <span
                  className={`font-mono text-4xl font-bold tracking-[0.28em] tabular-nums ${
                    isExpired
                      ? 'text-slate-400 line-through dark:text-slate-600'
                      : 'text-indigo-600 dark:text-indigo-400'
                  }`}
                >
                  {pairing.pairingCode}
                </span>
                <button
                  type="button"
                  onClick={() => void handleCopy()}
                  disabled={isExpired}
                  title="Sao chép mã"
                  className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-slate-200 bg-white text-slate-600 transition hover:bg-slate-100 disabled:opacity-40 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700"
                >
                  {copied ? <Check className="h-4 w-4 text-emerald-600" /> : <Copy className="h-4 w-4" />}
                </button>
              </div>

              <div className="mt-4 flex items-center justify-center gap-1.5 text-sm">
                <Clock
                  className={`h-4 w-4 ${
                    isExpired
                      ? 'text-rose-500'
                      : remainingSeconds <= 60
                        ? 'text-amber-500'
                        : 'text-emerald-600 dark:text-emerald-400'
                  }`}
                />
                {isExpired ? (
                  <span className="font-medium text-rose-600 dark:text-rose-400">
                    Mã đã hết hạn — vui lòng tạo mã mới
                  </span>
                ) : (
                  <span className="text-slate-600 dark:text-slate-300">
                    Hết hạn sau{' '}
                    <span className="font-mono font-semibold tabular-nums text-slate-900 dark:text-white">
                      {formatCountdownSeconds(remainingSeconds)}
                    </span>
                  </span>
                )}
              </div>

              <p className="mt-2 text-[11px] text-slate-400 dark:text-slate-500">
                Thời điểm hết hạn: {formatDateTime(pairing.expiresAt)}
              </p>
            </div>
          ) : null}

          <p className="mt-3 text-xs text-slate-500 dark:text-slate-400">
            Lưu ý: Tạo mã mới sẽ tự động thu hồi mã ghép nối đang chờ trước đó (tối đa 6 lần/phút).
          </p>
        </div>

        <div className="mt-6 flex flex-wrap items-center justify-between gap-2">
          <button
            type="button"
            onClick={() => void requestNewCode()}
            disabled={loading}
            className="inline-flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 disabled:opacity-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            Tạo mã mới
          </button>

          <div className="flex items-center gap-2">
            {onPairedRefresh ? (
              <button
                type="button"
                onClick={() => {
                  onPairedRefresh();
                  onClose();
                }}
                className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700"
              >
                Đã ghép nối & làm mới
              </button>
            ) : (
              <button
                type="button"
                onClick={onClose}
                className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-indigo-700"
              >
                Đóng
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
