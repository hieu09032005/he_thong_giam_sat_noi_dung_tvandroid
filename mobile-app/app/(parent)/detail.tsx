import { router, useLocalSearchParams } from "expo-router";
import { Alert } from "react-native";
import { useDevices } from "../../src/devices";
import { useLoad, useAction } from "../../src/hooks";
import { api, message } from "../../src/services/api";
import { when } from "../../src/utils/rules";
import { Card, Button, Label, Page, Row, Empty } from "../../src/ui";
const bytes = (v: number | null) =>
  v == null ? null : (v / 1073741824).toFixed(2) + " GiB";
export default function Detail() {
  const id = Number(useLocalSearchParams<{ id: string }>().id);
  const list = useDevices();
  const q = useLoad(String(id), (s) => api.detail(id, s));
  const { busy, run } = useAction();
  const d = q.data?.[1];
  const fields = d
    ? {
        "Tên TV": d.deviceName,
        "Mã Agent": d.agentId,
        "Nhà sản xuất": d.manufacturer,
        "Thương hiệu": d.brand,
        "Mẫu máy": d.model,
        "Tên mã": d.deviceCodeName,
        Android: d.androidVersion,
        SDK: d.sdkInt,
        ABI: d.supportedAbis?.join(", "),
        "Lõi CPU": d.availableProcessors,
        "RAM tổng": bytes(d.totalRamBytes),
        "RAM trống": bytes(d.availableRamBytes),
        "Bộ nhớ tổng": bytes(d.totalStorageBytes),
        "Bộ nhớ trống": bytes(d.availableStorageBytes),
        "Màn hình":
          d.screenWidth && d.screenHeight
            ? d.screenWidth + " × " + d.screenHeight
            : null,
        "Chế độ TV":
          d.isTelevisionMode == null
            ? null
            : d.isTelevisionMode
              ? "Có"
              : "Không",
        "Cập nhật": when(d.deviceInfoUpdatedAt),
        "Liên lạc cuối": when(d.lastSeenAt),
        "Ghép nối": when(q.data?.[0].pairedAt),
      }
    : {};
  return (
    <Page title={d?.deviceName ?? "Chi tiết thiết bị"} load={q}>
      {d && (
        <>
          <Row>
            {(
              [
                ["Ứng dụng", "/apps"],
                ["Thống kê", "/usage"],
                ["Chính sách", "/policies"],
                ["Vi phạm", "/violations"],
              ] as const
            ).map(([title, path]) => (
              <Button
                key={path}
                title={title}
                onPress={() => {
                  list.select(id);
                  router.navigate(path);
                }}
              />
            ))}
          </Row>
          {!d.deviceInfoUpdatedAt && (
            <Empty text="TV chưa đồng bộ thông tin thiết bị." />
          )}
          <Card>
            {Object.entries(fields).map(([name, v]) => (
              <Row key={name}>
                <Label tone="muted">{name}</Label>
                <Label bold>{String(v ?? "—") || "—"}</Label>
              </Row>
            ))}
          </Card>
          <Button
            danger
            disabled={busy}
            title="Hủy liên kết"
            onPress={() =>
              Alert.alert(
                "Hủy liên kết " + d.deviceName + "?",
                "TV sẽ không thể tiếp tục đồng bộ với tài khoản này.",
                [
                  { text: "Giữ lại", style: "cancel" },
                  {
                    text: "Hủy liên kết",
                    style: "destructive",
                    onPress: () =>
                      run(
                        (s) => api.unlink(id, s),
                        () => {
                          list.reload();
                          router.replace("/devices");
                          Alert.alert("Đã hủy liên kết");
                        },
                        (e) => Alert.alert(message(e)),
                      ),
                  },
                ],
              )
            }
          />
        </>
      )}
    </Page>
  );
}
