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

export type BackendHealthStatus = 'UP' | 'DOWN' | 'UNREACHABLE';
