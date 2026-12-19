import type { PolicyType, ViolationType } from "../types/api";

/**
 * Danh sách package được bảo vệ theo đúng PolicyService.java phía Backend.
 */
export const PROTECTED_PACKAGES = new Set<string>([
  "android",
  "com.android.systemui",
  "com.android.settings",
  "com.android.tv.settings",
  "com.android.permissioncontroller",
  "com.google.android.permissioncontroller",
  "com.tvmonitoring.agent",
]);

export const MAX_ACTIVE_POLICIES_PER_DEVICE = 500;
export const MIN_DAILY_LIMIT_MINUTES = 1;
export const MAX_DAILY_LIMIT_MINUTES = 1440;
export const QUICK_DAILY_LIMIT_PRESETS = [15, 30, 60, 120] as const;

export const ANDROID_PACKAGE_REGEX = /^[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+$/;

export function isProtectedPackage(packageName: string): boolean {
  return PROTECTED_PACKAGES.has(packageName);
}

export function getPolicyTypeLabel(policyType: PolicyType | string): string {
  switch (policyType) {
    case "DAILY_TIME_LIMIT":
      return "Giới hạn thời gian hằng ngày";
    case "ALWAYS_RESTRICTED":
      return "Luôn hạn chế";
    default:
      return policyType;
  }
}

export function getViolationTypeLabel(
  violationType: ViolationType | string,
): string {
  switch (violationType) {
    case "LIMIT_REACHED":
      return "Đạt giới hạn thời gian";
    case "RESTRICTED":
      return "Ứng dụng bị hạn chế";
    default:
      return violationType;
  }
}

export function formatMinutesAsLabel(
  minutes: number | null | undefined,
): string {
  if (minutes === null || minutes === undefined || !Number.isFinite(minutes)) {
    return "Không giới hạn";
  }
  const safe = Math.floor(minutes);
  const hours = Math.floor(safe / 60);
  const rest = safe % 60;
  if (hours === 0) {
    return `${safe} phút/ngày`;
  }
  if (rest === 0) {
    return `${safe} phút/ngày (${hours} giờ)`;
  }
  return `${safe} phút/ngày (${hours} giờ ${rest} phút)`;
}

export function validateDailyLimitInput(raw: string): {
  value: number | null;
  error: string | null;
} {
  const trimmed = raw.trim();
  if (trimmed === "") {
    return {
      value: null,
      error: "Vui lòng nhập giới hạn thời gian (từ 1 đến 1440 phút/ngày).",
    };
  }
  if (!/^\d+$/.test(trimmed)) {
    return {
      value: null,
      error:
        "Giới hạn thời gian phải là số nguyên dương (không chứa ký tự hoặc số thập phân).",
    };
  }
  const parsed = Number(trimmed);
  if (
    !Number.isInteger(parsed) ||
    parsed < MIN_DAILY_LIMIT_MINUTES ||
    parsed > MAX_DAILY_LIMIT_MINUTES
  ) {
    return {
      value: null,
      error: `Giới hạn thời gian phải từ ${MIN_DAILY_LIMIT_MINUTES} đến ${MAX_DAILY_LIMIT_MINUTES} phút/ngày.`,
    };
  }
  return { value: parsed, error: null };
}

export const POLICY_SYNC_SAVED_MESSAGE =
  "Chính sách đã được lưu trên máy chủ. Android TV sẽ nhận thay đổi trong lần đồng bộ tiếp theo.";
