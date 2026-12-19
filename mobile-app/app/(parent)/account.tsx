import Constants from "expo-constants";
import { useSession } from "../../src/session";
import { useTheme } from "../../src/theme";
import { Label, Choice, Button, Card, Page } from "../../src/ui";
import { useLoad } from "../../src/hooks";
import { api } from "../../src/services/api";
export default function Account() {
  const session = useSession(),
    theme = useTheme();
  const me = useLoad("me", api.me);
  return (
    <Page title="Tài khoản" load={me}>
      {me.data && (
        <Card>
          <Label size={20} bold>
            {me.data.displayName}
          </Label>
          <Label>{me.data.email}</Label>
        </Card>
      )}
      <Card>
        <Label bold>Giao diện</Label>
        <Choice
          items={["Hệ thống", "Sáng", "Tối"] as const}
          value={theme.mode}
          onChange={theme.setMode}
        />
      </Card>
      <Label tone="muted">
        TVMonitoring · Phiên bản {Constants.expoConfig?.version}
      </Label>
      <Button danger title="Đăng xuất" onPress={session.logout} />
    </Page>
  );
}
