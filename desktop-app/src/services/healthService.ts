import { apiClient, ApiClientError } from './apiClient';
import type { BackendHealthStatus, HealthResponse } from '../types/api';

export interface BackendHealthResult {
  status: BackendHealthStatus;
  detail: string;
}

export const healthService = {
  async checkHealth(): Promise<BackendHealthResult> {
    try {
      const response = await apiClient.get<HealthResponse>('/health');
      if (response.data?.status === 'UP') {
        return {
          status: 'UP',
          detail: 'Backend và cơ sở dữ liệu đang hoạt động bình thường.',
        };
      }
      return {
        status: 'DOWN',
        detail: `Backend phản hồi trạng thái: ${response.data?.status ?? 'DOWN'}.`,
      };
    } catch (error) {
      if (error instanceof ApiClientError) {
        if (error.status === 503) {
          return {
            status: 'DOWN',
            detail: 'Backend đang chạy nhưng kiểm tra cơ sở dữ liệu thất bại (503).',
          };
        }
        return {
          status: 'UNREACHABLE',
          detail: error.message,
        };
      }
      return {
        status: 'UNREACHABLE',
        detail: 'Không thể kết nối tới Backend.',
      };
    }
  },
};
