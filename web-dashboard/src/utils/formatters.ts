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
  if (diffSeconds < 0) {
    return 'Vừa xong';
  }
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
