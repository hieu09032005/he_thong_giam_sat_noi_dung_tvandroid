export const RECENT_CONNECTION_THRESHOLD_SECONDS = 120;
export const RECENT_CONNECTION_THRESHOLD_MS =
  RECENT_CONNECTION_THRESHOLD_SECONDS * 1000;

export type DeviceConnectionState = "RECENT" | "STALE";

/**
 * Xác định trạng thái kết nối gần đây dựa trên lastSeenAt với ngưỡng 120 giây.
 * Lưu ý: Đây không phải trạng thái bật hoặc tắt nguồn TV.
 */
export function getDeviceConnectionState(
  lastSeenAt: string | null,
  nowMs: number = Date.now(),
): DeviceConnectionState {
  if (!lastSeenAt) {
    return "STALE";
  }
  const seenMs = Date.parse(lastSeenAt);
  if (Number.isNaN(seenMs)) {
    return "STALE";
  }
  const diffMs = nowMs - seenMs;
  return diffMs <= RECENT_CONNECTION_THRESHOLD_MS ? "RECENT" : "STALE";
}

export function isDeviceRecentlyConnected(
  lastSeenAt: string | null,
  nowMs: number = Date.now(),
): boolean {
  return getDeviceConnectionState(lastSeenAt, nowMs) === "RECENT";
}
