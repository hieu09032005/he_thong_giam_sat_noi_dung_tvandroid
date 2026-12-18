import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios';
import type { ApiErrorBody } from '../types/api';

export class ApiClientError extends Error {
  status: number | null;
  code: string;
  isNetworkError: boolean;

  constructor(
    message: string,
    options: { status?: number | null; code?: string; isNetworkError?: boolean } = {},
  ) {
    super(message);
    this.name = 'ApiClientError';
    this.status = options.status ?? null;
    this.code = options.code ?? 'unknown_error';
    this.isNetworkError = options.isNetworkError ?? false;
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
  if (inMemoryAccessToken) {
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
    return 'Không thể kết nối tới Backend. Vui lòng kiểm tra dịch vụ Backend trên cổng 8080.';
  }

  const code = body?.code;

  switch (code) {
    case 'invalid_credentials':
      return 'Email hoặc mật khẩu không đúng.';
    case 'email_in_use':
      return 'Email này đã được đăng ký. Vui lòng sử dụng email khác hoặc đăng nhập.';
    case 'invalid_request':
      return 'Thông tin gửi lên không hợp lệ. Vui lòng kiểm tra lại các trường đã nhập.';
    case 'unauthorized':
      return 'Phiên đăng nhập đã hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại.';
    case 'forbidden':
      return 'Bạn không có quyền thực hiện thao tác này.';
    case 'device_not_found':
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
    return 'Không thể kết nối tới Backend qua proxy. Hãy đảm bảo Backend đang chạy.';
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
    const status = error.response?.status ?? null;
    const body = error.response?.data;
    const requestUrl = error.config?.url ?? '';
    const isAuthPublicEndpoint =
      requestUrl.includes('/auth/login') || requestUrl.includes('/auth/register');
    const isNetworkError = !error.response;

    if (status === 401 && !isAuthPublicEndpoint && inMemoryAccessToken) {
      inMemoryAccessToken = null;
      unauthorizedHandler?.();
    }

    const message = translateApiError(status, body, isNetworkError);
    return Promise.reject(
      new ApiClientError(message, {
        status,
        code: body?.code ?? (isNetworkError ? 'network_error' : 'http_error'),
        isNetworkError,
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
