import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios';
import type { ApiErrorBody } from '../types/api';

export class ApiClientError extends Error {
  status: number | null;
  code: string;
  isNetworkError: boolean;
  isVersionConflict: boolean;
  isDuplicatePolicy: boolean;

  constructor(
    message: string,
    options: {
      status?: number | null;
      code?: string;
      isNetworkError?: boolean;
      isVersionConflict?: boolean;
      isDuplicatePolicy?: boolean;
    } = {},
  ) {
    super(message);
    this.name = 'ApiClientError';
    this.status = options.status ?? null;
    this.code = options.code ?? 'unknown_error';
    this.isNetworkError = options.isNetworkError ?? false;
    this.isVersionConflict = options.isVersionConflict ?? false;
    this.isDuplicatePolicy = options.isDuplicatePolicy ?? false;
  }
}

let inMemoryAccessToken: string | null = null;
let unauthorizedHandler: (() => void) | null = null;

export function setInMemoryToken(token: string | null): void {
  inMemoryAccessToken = token;
}

export function getInMemoryToken(): string | null {
  return inMemoryAccessToken;
}

export function setUnauthorizedHandler(handler: (() => void) | null): void {
  unauthorizedHandler = handler;
}

export const apiClient = axios.create({
  baseURL: '/api/v1',
  timeout: 10000,
  headers: {
    'Content-Type': 'application/json',
  },
});

apiClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  if (inMemoryAccessToken && !['/auth/login', '/auth/register', '/health'].includes(config.url ?? '')) {
    config.headers.Authorization = `Bearer ${inMemoryAccessToken}`;
  }
  return config;
});

function translateApiError(
  status: number | null,
  body: ApiErrorBody | undefined,
  isNetworkError: boolean,
): string {
  if (isNetworkError) {
    return 'Không thể kết nối tới Backend. Vui lòng kiểm tra dịch vụ Backend.';
  }

  const code = body?.code;
  const rawMessage = body?.message ?? '';

  switch (code) {
    case 'invalid_credentials':
      return 'Email hoặc mật khẩu không đúng.';
    case 'email_in_use':
      return 'Email này đã được đăng ký. Vui lòng sử dụng email khác hoặc đăng nhập.';
    case 'invalid_request':
      if (rawMessage.includes('Protected package')) {
        return 'Ứng dụng này thuộc nhóm hệ thống được bảo vệ và không thể áp dụng chính sách hạn chế.';
      }
      if (rawMessage.includes('present in the latest inventory')) {
        return 'Ứng dụng không còn hiện diện trong danh sách inventory gần nhất của thiết bị.';
      }
      if (rawMessage.includes('Daily limit must be between 1 and 1440')) {
        return 'Giới hạn thời gian hằng ngày phải là số nguyên từ 1 đến 1440 phút.';
      }
      if (rawMessage.includes('Always restricted has no daily limit')) {
        return 'Chính sách "Luôn hạn chế" không sử dụng giới hạn số phút.';
      }
      if (rawMessage.includes('Policy type is invalid')) {
        return 'Loại chính sách không hợp lệ.';
      }
      if (rawMessage.includes('Package name is invalid')) {
        return 'Tên package ứng dụng không hợp lệ.';
      }
      if (rawMessage.includes('Violation date range is invalid')) {
        return 'Khoảng ngày tra cứu vi phạm không hợp lệ (tối đa 31 ngày).';
      }
      if (rawMessage.includes('Violation type is invalid')) {
        return 'Loại vi phạm không hợp lệ.';
      }
      if (rawMessage.includes('Pagination is invalid')) {
        return 'Tham số phân trang không hợp lệ.';
      }
      return 'Thông tin gửi lên không hợp lệ. Vui lòng kiểm tra lại các trường đã nhập.';
    case 'conflict':
      if (rawMessage.includes('Policy version conflict')) {
        return 'Chính sách đã được thay đổi ở nơi khác. Hệ thống sẽ tải lại phiên bản mới nhất để bạn thực hiện lại.';
      }
      if (rawMessage.includes('active policy already exists')) {
        return 'Ứng dụng này đã có một chính sách đang tồn tại trên thiết bị.';
      }
      if (rawMessage.includes('version overflow')) {
        return 'Phiên bản chính sách đã vượt quá giới hạn cho phép.';
      }
      return 'Xung đột dữ liệu với trạng thái hiện tại trên máy chủ. Vui lòng tải lại và thử lại.';
    case 'policy_limit':
      return 'Thiết bị đã đạt giới hạn tối đa 500 chính sách đang hoạt động.';
    case 'unauthorized':
      return 'Phiên đăng nhập đã hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại.';
    case 'forbidden':
      return 'Bạn không có quyền thực hiện thao tác này.';
    case 'device_not_found':
      if (rawMessage.toLowerCase().includes('policy')) {
        return 'Không tìm thấy thiết bị hoặc chính sách (có thể đã bị xóa hoặc hủy liên kết).';
      }
      return 'Không tìm thấy thiết bị hoặc thiết bị đã được hủy liên kết.';
    case 'rate_limited':
      return 'Bạn thao tác quá nhanh. Vui lòng đợi khoảng 1 phút rồi thử lại.';
    case 'pairing_unavailable':
      return 'Hệ thống tạm thời không thể tạo mã ghép nối. Vui lòng thử lại sau.';
    case 'service_unavailable':
      return 'Dịch vụ Backend hoặc cơ sở dữ liệu tạm thời không khả dụng.';
    case 'request_too_large':
      return 'Dữ liệu gửi lên vượt quá dung lượng cho phép.';
    case 'result_too_large':
      return 'Khoảng thời gian truy vấn có quá nhiều bản ghi thống kê. Vui lòng thu hẹp khoảng ngày.';
    default:
      break;
  }

  if (status === 401) {
    return 'Phiên đăng nhập đã hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại.';
  }
  if (status === 409) return 'Xung đột dữ liệu. Vui lòng kiểm tra phiên bản mới nhất.';
  if (status === 400 || status === 422) return 'Dữ liệu không hợp lệ.';
  if (status === 403) {
    return 'Bạn không có quyền truy cập tài nguyên này.';
  }
  if (status === 404) {
    return 'Không tìm thấy dữ liệu được yêu cầu.';
  }
  if (status === 429) {
    return 'Quá nhiều yêu cầu trong thời gian ngắn. Vui lòng thử lại sau.';
  }
  if (status === 502 || status === 504) {
    return 'Không thể kết nối tới Backend. Hãy đảm bảo Backend đang chạy.';
  }
  if (status === 503) {
    return 'Backend tạm thời không khả dụng (503).';
  }
  if (status && status >= 500) {
    return 'Lỗi máy chủ Backend. Vui lòng thử lại sau.';
  }

  return body?.message || 'Đã xảy ra lỗi khi gọi API.';
}

apiClient.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiErrorBody>) => {
    if (axios.isCancel(error)) return Promise.reject(error);
    const status = error.response?.status ?? null;
    const body = error.response?.data;
    const requestUrl = error.config?.url ?? '';
    const isAuthPublicEndpoint =
      requestUrl.includes('/auth/login') || requestUrl.includes('/auth/register');
    const isNetworkError = !error.response || body?.code === 'network_error';

    if (status === 401 && !isAuthPublicEndpoint && inMemoryAccessToken &&
        error.config?.headers.Authorization === 'Bearer ' + inMemoryAccessToken) {
      inMemoryAccessToken = null;
      unauthorizedHandler?.();
    }

    const rawMessage = body?.message ?? '';
    const isVersionConflict =
      status === 409 && body?.code === 'conflict' && rawMessage.includes('Policy version conflict');
    const isDuplicatePolicy =
      status === 409 &&
      body?.code === 'conflict' &&
      rawMessage.includes('active policy already exists');

    const message = error.code === 'ECONNABORTED' ? 'Backend phản hồi quá chậm. Vui lòng thử lại.' : translateApiError(status, body, isNetworkError);
    return Promise.reject(
      new ApiClientError(message, {
        status,
        code: body?.code ?? (isNetworkError ? 'network_error' : 'http_error'),
        isNetworkError,
        isVersionConflict,
        isDuplicatePolicy,
      }),
    );
  },
);

export function isRequestCanceled(error: unknown): boolean {
  return axios.isCancel(error) || (error instanceof Error && error.name === 'CanceledError');
}

export function getErrorMessage(error: unknown): string {
  if (error instanceof ApiClientError) {
    return error.message;
  }
  if (error instanceof Error && error.message) {
    return error.message;
  }
  return 'Đã xảy ra lỗi không xác định.';
}
