import { useCallback, useRef, useState, useLayoutEffect } from "react";
import { useFocusEffect } from "expo-router";
import { message } from "./services/api";

export function useLoad<T>(
  key: string,
  read: (signal: AbortSignal) => Promise<T>,
) {
  const [state, set] = useState<{ key: string; data?: T; error?: string }>({
    key: "",
  });
  const [tick, bump] = useState(0);
  const requestKey = JSON.stringify([key, tick]);
  const reload = useCallback(() => bump((n) => n + 1), []);
  const current = useRef(read);
  useLayoutEffect(() => {
    current.current = read;
  }, [read]);
  useFocusEffect(
    useCallback(() => {
      const ctrl = new AbortController();
      const key = requestKey;
      set({ key });
      current.current(ctrl.signal).then(
        (data) => {
          if (!ctrl.signal.aborted) set({ key, data });
        },
        (e) => {
          if (!ctrl.signal.aborted) set({ key, error: message(e) });
        },
      );
      return () => ctrl.abort();
    }, [requestKey]),
  );
  const value = state.key === requestKey ? state : { key: requestKey };
  return {
    data: value.data,
    error: value.error,
    loading: !value.data && !value.error,
    reload,
  };
}
export function useAction() {
  const [busy, setBusy] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useFocusEffect(
    useCallback(() => {
      setBusy(false);
      return () => {
        pending.current?.abort();
        pending.current = null;
      };
    }, []),
  );
  async function run<T>(
    send: (signal: AbortSignal) => Promise<T>,
    success: (data: T) => void,
    fail: (e: unknown) => void,
  ) {
    if (pending.current) return;
    const ctrl = new AbortController();
    pending.current = ctrl;
    setBusy(true);
    try {
      const data = await send(ctrl.signal);
      if (!ctrl.signal.aborted) success(data);
    } catch (e) {
      if (!ctrl.signal.aborted) fail(e);
    } finally {
      if (ctrl === pending.current) {
        pending.current = null;
        setBusy(false);
      }
    }
  }
  return { run, busy };
}
