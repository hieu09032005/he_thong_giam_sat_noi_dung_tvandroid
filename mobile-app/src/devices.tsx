import {
  createContext,
  useContext,
  useState,
  useEffect,
  useCallback,
  type ReactNode,
} from "react";
import { router } from "expo-router";
import { api, message } from "./services/api";
import type { DeviceProfile } from "./types/api";
import { Button, Row, State, Empty, Label } from "./ui";

function useList() {
  const [data, set] = useState<DeviceProfile[]>();
  const [error, fail] = useState("");
  const [tick, bump] = useState(0);
  const [selected, select] = useState<number>();
  const reload = useCallback(() => {
    set(undefined);
    fail("");
    bump((x) => x + 1);
  }, []);
  useEffect(() => {
    const ctrl = new AbortController();
    api.devices(ctrl.signal).then(
      (rows) => {
        if (!ctrl.signal.aborted) set(rows);
      },
      (e) => {
        if (!ctrl.signal.aborted) fail(message(e));
      },
    );
    return () => ctrl.abort();
  }, [tick]);
  const device = data?.find((d) => d.id === selected) ?? data?.[0];
  return { data, loading: !data && !error, error, reload, device, select };
}
const Context = createContext<ReturnType<typeof useList> | null>(null);
export function DeviceProvider({ children }: { children: ReactNode }) {
  const state = useList();
  return <Context.Provider value={state}>{children}</Context.Provider>;
}
export const useDevices = () => useContext(Context)!;
export function Choose({ children }: { children: (id: number) => ReactNode }) {
  const list = useDevices();
  if (!list.device)
    return (
      <>
        <State load={list} />
        {list.data && (
          <>
            <Empty text="Chưa có TV được ghép nối." />
            <Button title="Ghép nối TV" onPress={() => router.push("/pair")} />
          </>
        )}
      </>
    );
  return (
    <>
      <Label bold>Chọn thiết bị</Label>
      <Row>
        {list.data?.map((d) => (
          <Button
            key={d.id}
            title={d.deviceName}
            primary={d.id === list.device?.id}
            onPress={() => list.select(d.id)}
          />
        ))}
      </Row>
      <Selected key={list.device.id}>{children(list.device.id)}</Selected>
    </>
  );
}
function Selected({ children }: { children: ReactNode }) {
  return <>{children}</>;
}
