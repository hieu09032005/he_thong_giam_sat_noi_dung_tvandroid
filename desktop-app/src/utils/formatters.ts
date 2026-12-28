const viDateTimeFormatter = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short',
  timeStyle: 'medium',
});

export function formatDateTime(isoString: string | null | undefined): string {
  if (!isoString) {
    return 'Chưa có dữ liệu';
  }
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return 'Không xác định';
  }
  return viDateTimeFormatter.format(date);
}

export function formatRelativeTime(
  isoString: string | null | undefined,
  nowMs: number = Date.now(),
): string {
  if (!isoString) {
    return 'Chưa từng kết nối';
  }
  const targetMs = Date.parse(isoString);
  if (Number.isNaN(targetMs)) {
    return 'Không xác định';
  }
  const diffSeconds = Math.floor((nowMs - targetMs) / 1000);
  if (diffSeconds < 10) {
    return 'Vừa xong';
  }
  if (diffSeconds < 60) {
    return `${diffSeconds} giây trước`;
  }
  const diffMinutes = Math.floor(diffSeconds / 60);
  if (diffMinutes < 60) {
    return `${diffMinutes} phút trước`;
  }
  const diffHours = Math.floor(diffMinutes / 60);
  if (diffHours < 24) {
    return `${diffHours} giờ trước`;
  }
  const diffDays = Math.floor(diffHours / 24);
  return `${diffDays} ngày trước`;
}

export function formatCountdownSeconds(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds));
  const minutes = Math.floor(safe / 60);
  const seconds = safe % 60;
  return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

export function getUtf8ByteLength(value: string): number {
  return new TextEncoder().encode(value).length;
}

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes) || bytes < 0) {
    return 'Chưa có dữ liệu';
  }
  if (bytes === 0) {
    return '0 B';
  }
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  const exponent = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
  const value = bytes / 1024 ** exponent;
  const formatted = exponent === 0 ? value.toFixed(0) : value >= 100 ? value.toFixed(0) : value.toFixed(2);
  return `${formatted.replace(/\.00$/, '')} ${units[exponent]}`;
}

export function formatDurationMs(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || !Number.isFinite(ms) || ms < 0) {
    return 'Chưa có dữ liệu';
  }
  const totalSeconds = Math.floor(ms / 1000);
  if (totalSeconds === 0) {
    return ms > 0 ? '< 1 giây' : '0 giây';
  }
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;

  const parts: string[] = [];
  if (hours > 0) {
    parts.push(`${hours} giờ`);
  }
  if (minutes > 0) {
    parts.push(`${minutes} phút`);
  }
  if (seconds > 0 || parts.length === 0) {
    parts.push(`${seconds} giây`);
  }
  return parts.join(' ');
}

/**
 * Định dạng chuỗi ngày YYYY-MM-DD nguyên gốc từ Backend (calendar date theo múi giờ Agent)
 * thành DD/MM/YYYY mà không chuyển đổi múi giờ.
 */
export function formatCalendarDate(yyyyMmDd: string | null | undefined): string {
  if (!yyyyMmDd) {
    return 'Không xác định';
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(yyyyMmDd);
  if (!match) {
    return yyyyMmDd;
  }
  return `${match[3]}/${match[2]}/${match[1]}`;
}

export function formatShortCalendarDate(yyyyMmDd: string): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(yyyyMmDd);
  if (!match) {
    return yyyyMmDd;
  }
  return `${match[3]}/${match[2]}`;
}

export function toLocalIsoDate(date: Date): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

export function shiftLocalIsoDate(base: Date, deltaDays: number): string {
  const copy = new Date(base.getFullYear(), base.getMonth(), base.getDate() + deltaDays);
  return toLocalIsoDate(copy);
}

export function getCalendarDaysBetween(fromYmd: string, toYmd: string): number | null {
  const fromMatch = /^(\d{4})-(\d{2})-(\d{2})$/.exec(fromYmd);
  const toMatch = /^(\d{4})-(\d{2})-(\d{2})$/.exec(toYmd);
  if (!fromMatch || !toMatch) {
    return null;
  }
  const fromUtc = Date.UTC(Number(fromMatch[1]), Number(fromMatch[2]) - 1, Number(fromMatch[3]));
  const toUtc = Date.UTC(Number(toMatch[1]), Number(toMatch[2]) - 1, Number(toMatch[3]));
  return Math.round((toUtc - fromUtc) / 86_400_000);
}
