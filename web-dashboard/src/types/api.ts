export interface ApiErrorBody {
  code?: string;
  message?: string;
}

export interface HealthResponse {
  status: 'UP' | 'DOWN' | string;
}

export interface RegisterRequest {
  email: string;
  password: string;
  displayName: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface AccessTokenResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
}

export interface ParentProfile {
  id: number;
  email: string;
  displayName: string;
  createdAt: string;
  updatedAt: string;
}

export interface DeviceProfile {
  id: number;
  agentId: string;
  deviceName: string;
  pairedAt: string;
  lastSeenAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PairingCodeResponse {
  pairingCode: string;
  expiresAt: string;
}

export interface DeviceInfoResponse {
  deviceId: number;
  deviceName: string;
  agentId: string;
  manufacturer: string | null;
  brand: string | null;
  model: string | null;
  deviceCodeName: string | null;
  androidVersion: string | null;
  sdkInt: number | null;
  supportedAbis: string[];
  availableProcessors: number | null;
  totalRamBytes: number | null;
  availableRamBytes: number | null;
  totalStorageBytes: number | null;
  availableStorageBytes: number | null;
  screenWidth: number | null;
  screenHeight: number | null;
  isTelevisionMode: boolean | null;
  lastSeenAt: string | null;
  deviceInfoUpdatedAt: string | null;
}

export interface ApplicationResponse {
  packageName: string;
  appName: string | null;
  versionName: string | null;
  versionCode: number | null;
  isSystemApp: boolean | null;
  isUpdatedSystemApp: boolean | null;
  isEnabled: boolean | null;
  firstInstallAt: string | null;
  lastUpdateAt: string | null;
  isPresent: boolean;
  updatedAt: string;
}

export interface ApplicationPage {
  items: ApplicationResponse[];
  page: number;
  size: number;
  hasNext: boolean;
}

export interface UsageResponse {
  packageName: string;
  appName: string;
  usageDate: string;
  totalForegroundMillis: number;
  launchCount: number;
  lastUsedAt: string | null;
  sourceUpdatedAt: string;
}

export interface UsagePage {
  items: UsageResponse[];
  page: number;
  size: number;
  hasNext: boolean;
}

export interface UsageSummaryItem {
  packageName: string;
  appName: string;
  totalForegroundMillis: number;
  launchCount: number;
}

export interface UsageSummaryResponse {
  from: string;
  to: string;
  totalObservedForegroundMillis: number;
  totalObservedLaunchCount: number;
  mostUsedPackageName: string | null;
  applications: UsageSummaryItem[];
}

export type BackendHealthStatus = 'UP' | 'DOWN' | 'UNREACHABLE';
