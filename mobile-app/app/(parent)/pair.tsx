import { useCallback, useState, useEffect } from "react";
import { router, useFocusEffect } from "expo-router";
import { Alert } from "react-native";
import * as Clipboard from "expo-clipboard";
import { api, message } from "../../src/services/api";
import type { PairingCodeResponse } from "../../src/types/api";
import { useAction } from "../../src/hooks";
import { useDevices } from "../../src/devices";
import { when } from "../../src/utils/rules";
import { Label, Card, Button, Page } from "../../src/ui";
export default function Pair() {
  const [code, set] = useState<PairingCodeResponse>();
  const [now, time] = useState(Date.now);
  const list = useDevices();
  const { busy, run } = useAction();
  useFocusEffect(useCallback(() => () => set(undefined), []));
  useEffect(() => {
    if (!code) return;
    const t = setInterval(() => {
      const n = Date.now();
      time(n);
      if (n >= Date.parse(code.expiresAt)) set(undefined);
    }, 500);
    return () => clearInterval(t);
  }, [code]);
  const left = code
    ? Math.max(0, Math.ceil((Date.parse(code.expiresAt) - now) / 1000))
    : 0;
  return (
    <Page title="Ghép nối TV">
      <Card>
        <Label>
          Trên TVMonitoring Agent, mở phần kết nối máy chủ, xác thực PIN phụ
          huynh và nhập mã 6 chữ số.
        </Label>
        {code && left > 0 ? (
          <>
            <Label tone="primary" size={38} bold>
              {code.pairingCode}
            </Label>
            <Label>
              Còn {Math.floor(left / 60)}:{String(left % 60).padStart(2, "0")} ·
              Hết hạn {when(code.expiresAt)}
            </Label>
            <Button
              title="Sao chép mã"
              onPress={() =>
                Clipboard.setStringAsync(code.pairingCode).then(
                  () => Alert.alert("Đã sao chép mã"),
                  () => Alert.alert("Không thể sao chép"),
                )
              }
            />
          </>
        ) : (
          <Button
            primary
            disabled={busy}
            title="Tạo mã ghép nối"
            onPress={() =>
              run(
                api.pair,
                (v) => {
                  time(Date.now());
                  set(v);
                },
                (e) => Alert.alert(message(e)),
              )
            }
          />
        )}
        <Label tone="muted">Chỉ chia sẻ mã với TV bạn muốn liên kết.</Label>
      </Card>
      <Button
        title="Làm mới danh sách thiết bị"
        onPress={() => {
          list.reload();
          router.replace("/devices");
        }}
      />
    </Page>
  );
}
