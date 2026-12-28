import { apiClient } from './apiClient';
import type {
  CreatePolicyRequest,
  PolicyPage,
  PolicyResponse,
  UpdatePolicyRequest,
  ViolationPage,
  ViolationType,
} from '../types/api';

const MAX_FULL_FETCH_PAGES = 10;

export const policyService = {
  async listPolicies(
    deviceId: number,
    params: { page?: number; size?: number } = {},
    signal?: AbortSignal,
  ): Promise<PolicyPage> {
    const response = await apiClient.get<PolicyPage>(`/devices/${deviceId}/policies`, {
      params: {
        page: params.page ?? 0,
        size: params.size ?? 50,
      },
      signal,
    });
    return response.data;
  },

  async getAllPolicies(
    deviceId: number,
    signal?: AbortSignal,
  ): Promise<{ items: PolicyResponse[]; policyRevision: number; truncated: boolean }> {
    const items: PolicyResponse[] = [];
    let page = 0;
    let hasNext = true;
    let policyRevision = 0;

    while (hasNext && page < MAX_FULL_FETCH_PAGES) {
      const pageData = await policyService.listPolicies(
        deviceId,
        { page, size: 100 },
        signal,
      );
      if (page > 0 && pageData.policyRevision !== policyRevision) {
        throw new Error('Chính sách đã thay đổi trong lúc tải. Vui lòng tải lại.');
      }
      items.push(...pageData.items);
      policyRevision = pageData.policyRevision;
      hasNext = pageData.hasNext;
      page += 1;
    }

    return { items, policyRevision, truncated: hasNext };
  },

  async getPolicy(
    deviceId: number,
    policyId: number,
    signal?: AbortSignal,
  ): Promise<PolicyResponse> {
    const response = await apiClient.get<PolicyResponse>(
      `/devices/${deviceId}/policies/${policyId}`,
      { signal },
    );
    return response.data;
  },

  async createPolicy(
    deviceId: number,
    request: CreatePolicyRequest,
  ): Promise<PolicyResponse> {
    const response = await apiClient.post<PolicyResponse>(
      `/devices/${deviceId}/policies`,
      request,
    );
    return response.data;
  },

  async updatePolicy(
    deviceId: number,
    policyId: number,
    request: UpdatePolicyRequest,
  ): Promise<PolicyResponse> {
    const response = await apiClient.put<PolicyResponse>(
      `/devices/${deviceId}/policies/${policyId}`,
      request,
    );
    return response.data;
  },

  async deletePolicy(deviceId: number, policyId: number, expectedVersion: number): Promise<void> {
    await apiClient.delete(`/devices/${deviceId}/policies/${policyId}`, { params: { expectedVersion } });
  },

  async listViolations(
    deviceId: number,
    params: {
      from: string;
      to: string;
      packageName?: string;
      violationType?: ViolationType | '';
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ): Promise<ViolationPage> {
    const response = await apiClient.get<ViolationPage>(`/devices/${deviceId}/violations`, {
      params: {
        from: params.from,
        to: params.to,
        packageName: params.packageName || undefined,
        violationType: params.violationType || undefined,
        page: params.page ?? 0,
        size: params.size ?? 25,
      },
      signal,
    });
    return response.data;
  },
};
