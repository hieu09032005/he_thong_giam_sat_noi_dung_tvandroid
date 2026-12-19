import { useState } from "react";
import { Ionicons } from "@expo/vector-icons";
import { View, Text } from "react-native";
import { Page, Label, Input, Card, Button, Row } from "../src/ui";
import { useSession } from "../src/session";
import { validate } from "../src/utils/rules";
import { api, message, statusOf } from "../src/services/api";
import { useAction } from "../src/hooks";

export default function Login() {
  const session = useSession();
  const { busy, run } = useAction();
  const [register, change] = useState(false);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [name, setName] = useState("");
  const [note, setNote] = useState("");
  const [visible, toggle] = useState(false);
  function submit() {
    const body = { email: email.trim(), password };
    const error = validate(body.email, password, register ? name : undefined);
    if (error) {
      setNote(error);
      return;
    }
    setNote("");
    run(
      async (s) => {
        if (register)
          await api.register({ ...body, displayName: name.trim() }, s);
        else await session.login(body, s);
      },
      () => {
        if (register) {
          change(false);
          setPassword("");
          setNote("Đăng ký thành công. Hãy đăng nhập.");
        }
      },
      (e) =>
        setNote(statusOf(e) === 409 ? "Email đã được đăng ký." : message(e)),
    );
  }
  return (
    <Page top title="TVMonitoring">
      <View
        style={{
          backgroundColor: "#3631AB",
          padding: 24,
          borderRadius: 25,
          flexDirection: "row",
          alignItems: "center",
          gap: 14,
        }}
      >
        <View style={{ flex: 1, gap: 6 }}>
          <Text
            style={{
              color: "#99F6E4",
              fontWeight: "700",
              fontSize: 12,
              letterSpacing: 1.5,
            }}
          >
            DÀNH CHO PHỤ HUYNH
          </Text>
          <Text style={{ color: "white", fontSize: 20, fontWeight: "700" }}>
            Quản lý thời gian xem TV của gia đình
          </Text>
        </View>
        <View>
          <Ionicons name="tv-outline" color="#C2FFF0" size={70} />
          <Ionicons
            name="shield-checkmark"
            size={27}
            color="#C2FFF0"
            style={{ position: "absolute", top: 18, left: 22 }}
          />
        </View>
      </View>
      <Label size={24} bold>
        {register ? "Tạo tài khoản phụ huynh" : "Đăng nhập"}
      </Label>
      {!!(note || session.notice) && (
        <Label tone="primary" bold>
          {note || session.notice}
        </Label>
      )}
      {session.retry ? (
        <Card>
          <Button
            primary
            title="Thử khôi phục phiên"
            onPress={session.restore}
          />
          <Button title="Đăng xuất" onPress={session.logout} />
        </Card>
      ) : (
        <Card>
          {register && (
            <Input
              label="Tên hiển thị"
              value={name}
              onChangeText={setName}
              maxLength={100}
            />
          )}
          <Input
            label="Email"
            keyboardType="email-address"
            autoComplete="email"
            value={email}
            onChangeText={setEmail}
          />
          <Input
            label="Mật khẩu"
            autoComplete={register ? "new-password" : "current-password"}
            secureTextEntry={!visible}
            value={password}
            onChangeText={setPassword}
            onSubmitEditing={submit}
          />
          <Row>
            <Button
              title={visible ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
              onPress={() => toggle(!visible)}
            />
          </Row>
          {register && (
            <Label tone="muted">Ít nhất 8 ký tự, tối đa 72 byte UTF-8.</Label>
          )}
          <Button
            primary
            title={busy ? "Đang xử lý…" : register ? "Đăng ký" : "Đăng nhập"}
            disabled={busy}
            onPress={submit}
          />
          <Button
            disabled={busy}
            title={register ? "Quay lại đăng nhập" : "Tạo tài khoản"}
            onPress={() => {
              change(!register);
              setPassword("");
              toggle(false);
              setNote("");
            }}
          />
        </Card>
      )}
    </Page>
  );
}
