import { router } from "expo-router";
import { Text, View } from "react-native";
import { Ionicons } from "@expo/vector-icons";
import { useEffect, useState } from "react";
import { isDeviceRecentlyConnected } from "./utils/deviceStatus";
import { when } from "./utils/rules";
import { useSession } from "./session";
import { useDevices } from "./devices";
import { api } from "./services/api";
import { useLoad } from "./hooks";
import { Label, Card, Button, Page, Row, Empty, Badge } from "./ui";

export default function Overview({
  devicesOnly = false,
}: {
  devicesOnly?: boolean;
}) {
  const list = useDevices();
  const { profile } = useSession();
  const health = useLoad("health", async (s) =>
    devicesOnly ? { status: "" } : api.health(s),
  );
  const [now, time] = useState(Date.now);
  useEffect(() => {
    const t = setInterval(() => time(Date.now()), 15000);
    return () => clearInterval(t);
  }, []);
  const recent = list.data?.filter((d) =>
    isDeviceRecentlyConnected(d.lastSeenAt, now),
  ).length;
  return (
    <Page
      top
      title={
        devicesOnly ? "Thiết bị của bạn" : "Xin chào, " + profile?.displayName
      }
      load={{
        ...list,
        reload: () => {
          list.reload();
          health.reload();
        },
      }}
    >
      {!devicesOnly && (
        <>
          <Row>
            <Badge ok={health.data?.status === "UP"}>
              Máy chủ ·{" "}
              {health.loading
                ? "Đang kiểm tra"
                : health.data?.status === "UP"
                  ? "Sẵn sàng"
                  : "Chưa kết nối"}
            </Badge>
            <Button
              icon="person-circle-outline"
              title="Tài khoản"
              onPress={() => router.push("/account")}
            />
          </Row>
          {list.data && (
            <View
              style={{
                backgroundColor: "#3730A3",
                padding: 22,
                gap: 16,
                borderRadius: 24,
              }}
            >
              <Row>
                <Ionicons name="tv-outline" color="#99F6E4" size={32} />
                <Text
                  style={{ fontSize: 23, fontWeight: "700", color: "white" }}
                >
                  {list.data.length} TV đã liên kết
                </Text>
              </Row>
              <Text
                style={{ color: "#CCFBF1", fontSize: 17, fontWeight: "600" }}
              >
                {recent} kết nối gần đây
              </Text>
              <Text style={{ color: "white", fontSize: 16 }}>
                {list.data.length - (recent ?? 0)} chưa kết nối gần đây
              </Text>
              <Text style={{ color: "#E0E7FF", lineHeight: 20 }}>
                Dựa trên liên lạc trong 120 giây qua, không phản ánh TV đang bật
                hay tắt.
              </Text>
            </View>
          )}
          <Row>
            <Button
              title="Thống kê"
              icon="bar-chart-outline"
              onPress={() => router.navigate("/usage")}
            />
            <Button
              title="Chính sách"
              icon="shield-outline"
              onPress={() => router.navigate("/policies")}
            />
            <Button
              title="Lịch sử vi phạm"
              icon="time-outline"
              onPress={() => router.push("/violations")}
            />
          </Row>
        </>
      )}
      <Button
        title="Ghép nối TV"
        primary
        icon="add"
        onPress={() => router.push("/pair")}
      />
      {list.data?.length === 0 && (
        <Empty text="Chưa có TV liên kết. Tạo mã và nhập trên TV để bắt đầu." />
      )}
      {list.data?.map((d) => (
        <Card key={d.id}>
          <Label size={19} bold>
            {d.deviceName}
          </Label>
          <Badge ok={isDeviceRecentlyConnected(d.lastSeenAt, now)}>
            {isDeviceRecentlyConnected(d.lastSeenAt, now)
              ? "Kết nối gần đây"
              : "Chưa kết nối gần đây"}
          </Badge>
          <Label tone="muted">Liên lạc cuối · {when(d.lastSeenAt)}</Label>
          <Button
            title="Xem chi tiết"
            onPress={() => {
              list.select(d.id);
              router.push({ pathname: "/detail", params: { id: d.id } });
            }}
          />
        </Card>
      ))}
    </Page>
  );
}
