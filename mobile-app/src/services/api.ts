import * as axios from "axios";
import { origin, errorText } from "../utils/rules";
import type {
  AccessTokenResponse,
  ParentProfile,
  RegisterRequest,
  LoginRequest,
  DeviceProfile,
  DeviceInfoResponse,
  ApplicationResponse,
  PairingCodeResponse,
  UsageSummaryResponse,
  UsageResponse,
  ViolationPage,
  PolicyResponse,
  PolicyPage,
  CreatePolicyRequest,
  UpdatePolicyRequest,
  HealthResponse,
} from "../types/api";

export const host = origin(
  process.env.EXPO_PUBLIC_API_BASE_URL ??
    (__DEV__ ? "http://10.0.2.2:8080" : ""),
  __DEV__,
);
const http = axios.create({
  baseURL: (host ?? "") + "/api/v1",
  timeout: 15000,
});
let session: string | undefined;
let invalidate: () => void = () => {};
export function authorize(token?: string, on401 = () => {}) {
  session = token;
  invalidate = on401;
}
http.interceptors.request.use(
  (c) => {
    if (!host) throw Error("Invalid configuration");
    if (!["/auth/login", "/auth/register", "/health"].includes(c.url ?? "")) {
      if (!session) throw new axios.CanceledError();
      c.headers.Authorization = "Bearer " + session;
    }
    return c;
  },
  (error) => {
    throw error;
  },
  { synchronous: true },
);
http.interceptors.response.use(
  (r) => r,
  (e) => {
    if (
      axios.isAxiosError(e) &&
      e.response?.status === 401 &&
      session &&
      e.config?.headers.Authorization === "Bearer " + session
    )
      invalidate();
    return Promise.reject(e);
  },
);
export const statusOf = (e: unknown) =>
  axios.isAxiosError(e) ? e.response?.status : undefined;
export const message = (e: unknown) =>
  !host
    ? "Chưa có địa chỉ máy chủ hợp lệ. Bản phát hành yêu cầu HTTPS."
    : errorText(statusOf(e));
type Params = Record<string, unknown>;
const get = async <T>(path: string, signal: AbortSignal, params?: Params) =>
  (await http.get<T>(path, { signal, params })).data;
async function pages<T>(
  path: string,
  signal: AbortSignal,
  params: Params = {},
) {
  const items: T[] = [];
  let revision: number | undefined;
  for (let page = 0; ; page++) {
    const data = await get<{
      items: T[];
      hasNext: boolean;
      policyRevision?: number;
    }>(path, signal, { ...params, page, size: 100 });
    if (page && revision !== data.policyRevision)
      throw Error("Snapshot changed");
    revision = data.policyRevision;
    items.push(...data.items);
    if (!data.hasNext) return { items, revision };
    if (!data.items.length || page >= 100000) throw Error("Invalid page");
  }
}
const base = (id: number) => "/devices/" + id;
const policies = (id: number) => base(id) + "/policies";
export const api = {
  login: async (body: LoginRequest, signal: AbortSignal) =>
    (await http.post<AccessTokenResponse>("/auth/login", body, { signal }))
      .data,
  register: (body: RegisterRequest, signal: AbortSignal) =>
    http.post<ParentProfile>("/auth/register", body, { signal }),
  me: (s: AbortSignal) => get<ParentProfile>("/auth/me", s),
  health: (s: AbortSignal) => get<HealthResponse>("/health", s),
  devices: (s: AbortSignal) => get<DeviceProfile[]>("/devices", s),
  detail: (id: number, s: AbortSignal) =>
    Promise.all([
      get<DeviceProfile>(base(id), s),
      get<DeviceInfoResponse>(base(id) + "/info", s),
    ]),
  pair: async (s: AbortSignal) =>
    (
      await http.post<PairingCodeResponse>("/pairing/codes", null, {
        signal: s,
      })
    ).data,
  unlink: (id: number, s: AbortSignal) => http.delete(base(id), { signal: s }),
  apps: async (id: number, s: AbortSignal) =>
    (
      await pages<ApplicationResponse>(base(id) + "/applications", s, {
        includeAbsent: true,
      })
    ).items,
  usage: async (id: number, params: Params, s: AbortSignal) =>
    Promise.all([
      get<UsageSummaryResponse>(base(id) + "/usage/summary", s, params),
      pages<UsageResponse>(base(id) + "/usage", s, params),
    ]),
  policies: (id: number, s: AbortSignal) =>
    pages<PolicyPage["items"][number]>(policies(id), s),
  create: (id: number, body: CreatePolicyRequest, s: AbortSignal) =>
    http.post<PolicyResponse>(policies(id), body, { signal: s }),
  edit: (
    id: number,
    p: PolicyResponse,
    body: UpdatePolicyRequest,
    s: AbortSignal,
  ) => http.put<PolicyResponse>(policies(id) + "/" + p.id, body, { signal: s }),
  remove: (id: number, p: PolicyResponse, s: AbortSignal) =>
    http.delete(policies(id) + "/" + p.id, {
      params: { expectedVersion: p.version },
      signal: s,
    }),
  violations: (id: number, params: Params, s: AbortSignal) =>
    get<ViolationPage>(base(id) + "/violations", s, params),
};
