import { apiClient } from './apiClient';
import type { DeviceProfile, PairingCodeResponse } from '../types/api';

export const deviceService = {
  async listDevices(): Promise<DeviceProfile[]> {
    const response = await apiClient.get<DeviceProfile[]>('/devices');
    return response.data;
  },

  async getDevice(id: number): Promise<DeviceProfile> {
    const response = await apiClient.get<DeviceProfile>(`/devices/${id}`);
    return response.data;
  },

  async unpairDevice(id: number): Promise<void> {
    await apiClient.delete(`/devices/${id}`);
  },

  async createPairingCode(): Promise<PairingCodeResponse> {
    const response = await apiClient.post<PairingCodeResponse>('/pairing/codes');
    return response.data;
  },
};
