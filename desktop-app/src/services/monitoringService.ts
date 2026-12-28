import { apiClient } from './apiClient';
import type {
  ApplicationPage,
  ApplicationResponse,
  DeviceInfoResponse,
  UsagePage,
  UsageResponse,
  UsageSummaryResponse,
} from '../types/api';

const MAX_FULL_FETCH_PAGES = 50;

export const monitoringService = {
  async getDeviceInfo(deviceId: number, signal?: AbortSignal): Promise<DeviceInfoResponse> {
    const response = await apiClient.get<DeviceInfoResponse>(`/devices/${deviceId}/info`, {
      signal,
    });
    return response.data;
  },

  async getApplications(
    deviceId: number,
    params: { includeAbsent?: boolean; page?: number; size?: number },
    signal?: AbortSignal,
  ): Promise<ApplicationPage> {
    const response = await apiClient.get<ApplicationPage>(`/devices/${deviceId}/applications`, {
      params: {
        includeAbsent: params.includeAbsent ?? false,
        page: params.page ?? 0,
        size: params.size ?? 25,
      },
      signal,
    });
    return response.data;
  },

  async getAllApplications(
    deviceId: number,
    includeAbsent: boolean,
    signal?: AbortSignal,
  ): Promise<{ items: ApplicationResponse[]; truncated: boolean }> {
    const items: ApplicationResponse[] = [];
    let page = 0;
    let hasNext = true;

    while (hasNext && page < MAX_FULL_FETCH_PAGES) {
      const pageData = await monitoringService.getApplications(
        deviceId,
        { includeAbsent, page, size: 100 },
        signal,
      );
      items.push(...pageData.items);
      hasNext = pageData.hasNext;
      page += 1;
    }

    return { items, truncated: hasNext };
  },

  async getUsage(
    deviceId: number,
    params: {
      from: string;
      to: string;
      packageName?: string;
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ): Promise<UsagePage> {
    const response = await apiClient.get<UsagePage>(`/devices/${deviceId}/usage`, {
      params: {
        from: params.from,
        to: params.to,
        packageName: params.packageName || undefined,
        page: params.page ?? 0,
        size: params.size ?? 50,
      },
      signal,
    });
    return response.data;
  },

  async getAllUsage(
    deviceId: number,
    params: { from: string; to: string; packageName?: string },
    signal?: AbortSignal,
  ): Promise<{ items: UsageResponse[]; truncated: boolean }> {
    const items: UsageResponse[] = [];
    let page = 0;
    let hasNext = true;

    while (hasNext && page < MAX_FULL_FETCH_PAGES) {
      const pageData = await monitoringService.getUsage(
        deviceId,
        {
          from: params.from,
          to: params.to,
          packageName: params.packageName,
          page,
          size: 100,
        },
        signal,
      );
      items.push(...pageData.items);
      hasNext = pageData.hasNext;
      page += 1;
    }

    return { items, truncated: hasNext };
  },

  async getUsageSummary(
    deviceId: number,
    params: { from: string; to: string; packageName?: string },
    signal?: AbortSignal,
  ): Promise<UsageSummaryResponse> {
    const response = await apiClient.get<UsageSummaryResponse>(`/devices/${deviceId}/usage/summary`, {
      params: {
        from: params.from,
        to: params.to,
        packageName: params.packageName || undefined,
      },
      signal,
    });
    return response.data;
  },
};
