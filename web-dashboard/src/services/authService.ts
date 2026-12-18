import { apiClient } from './apiClient';
import type {
  AccessTokenResponse,
  LoginRequest,
  ParentProfile,
  RegisterRequest,
} from '../types/api';

export const authService = {
  async register(payload: RegisterRequest): Promise<ParentProfile> {
    const response = await apiClient.post<ParentProfile>('/auth/register', payload);
    return response.data;
  },

  async login(payload: LoginRequest): Promise<AccessTokenResponse> {
    const response = await apiClient.post<AccessTokenResponse>('/auth/login', payload);
    return response.data;
  },

  async getMe(): Promise<ParentProfile> {
    const response = await apiClient.get<ParentProfile>('/auth/me');
    return response.data;
  },
};
