import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { AppState } from "react-native";
import * as SecureStore from "expo-secure-store";
import { api, authorize, host, message, statusOf } from "./services/api";
import type { ParentProfile, LoginRequest } from "./types/api";
import { expired } from "./utils/rules";

const key = "parent.session.v1";
type Saved = { token: string; end: number; host: string | null };
interface Session {
  profile?: ParentProfile;
  busy: boolean;
  notice: string;
  retry: boolean;
  restore: () => void;
  logout: () => void;
  login: (body: LoginRequest, signal: AbortSignal) => Promise<void>;
}
const Context = createContext<Session | null>(null);
export const useSession = () => useContext(Context)!;
export function SessionProvider({ children }: { children: ReactNode }) {
  const [profile, setProfile] = useState<ParentProfile>();
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(true);
  const [retry, setRetry] = useState(false);
  const request = useRef<AbortController | null>(null);
  const [until, setUntil] = useState(0);
  const logout = useCallback(async (reason = "") => {
    request.current?.abort();
    authorize();
    setBusy(true);
    setProfile(undefined);
    setRetry(false);
    setUntil(0);
    setNotice(reason);
    try {
      await SecureStore.deleteItemAsync(key);
    } catch {
      setNotice(
        "Không thể xóa phiên khỏi bộ nhớ an toàn. Hãy thử đăng xuất lại.",
      );
      setRetry(true);
    } finally {
      setBusy(false);
    }
  }, []);
  const expire = useCallback(() => {
    void logout("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
  }, [logout]);
  useEffect(() => {
    if (!until) return;
    const timer = setTimeout(expire, Math.max(0, until - Date.now()));
    const subscription = AppState.addEventListener("change", (state) => {
      if (state === "active" && expired(until)) expire();
    });
    return () => {
      clearTimeout(timer);
      subscription.remove();
    };
  }, [until, expire]);
  const restore = useCallback(async () => {
    request.current?.abort();
    const ctrl = new AbortController();
    request.current = ctrl;
    try {
      const stored = await SecureStore.getItemAsync(key);
      if (!stored || ctrl.signal.aborted) return;
      const saved: Saved = JSON.parse(stored);
      if (!host || saved.host !== host || !saved.token || expired(saved.end)) {
        await logout("Vui lòng đăng nhập lại.");
        return;
      }
      authorize(saved.token, expire);
      setUntil(saved.end);
      const me = await api.me(ctrl.signal);
      if (!ctrl.signal.aborted) setProfile(me);
    } catch (e) {
      if (!ctrl.signal.aborted) {
        setNotice(message(e));
        setRetry(true);
      }
    } finally {
      if (!ctrl.signal.aborted) setBusy(false);
    }
  }, [logout, expire]);
  useEffect(() => {
    let mounted = true;
    Promise.resolve().then(() => {
      if (mounted) void restore();
    });
    return () => {
      mounted = false;
      request.current?.abort();
    };
  }, [restore]);
  async function login(body: LoginRequest, signal: AbortSignal) {
    const start = Date.now();
    const { accessToken: token, expiresIn } = await api.login(body, signal);
    if (signal.aborted) return;
    const end = start + expiresIn * 1000;
    if (!token || expired(end)) throw Error();
    authorize(token, expire);
    try {
      const me = await api.me(signal);
      if (signal.aborted) return;
      await SecureStore.setItemAsync(
        key,
        JSON.stringify({ token, end, host }),
        { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY },
      );
      if (signal.aborted) {
        await SecureStore.deleteItemAsync(key);
        return;
      }
      setNotice("");
      setUntil(end);
      setProfile(me);
    } catch (e) {
      authorize();
      if (statusOf(e) === 401) expire();
      throw e;
    }
  }
  return (
    <Context.Provider
      value={{
        profile,
        notice,
        retry,
        busy,
        restore: () => {
          setBusy(true);
          setRetry(false);
          setNotice("");
          void restore();
        },
        login,
        logout: () => void logout(),
      }}
    >
      {children}
    </Context.Provider>
  );
}
