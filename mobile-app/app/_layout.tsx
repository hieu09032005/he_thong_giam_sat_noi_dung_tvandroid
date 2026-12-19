import { Stack } from "expo-router";
import { ActivityIndicator, View } from "react-native";
import { SessionProvider, useSession } from "../src/session";
import { ThemeProvider, useTheme } from "../src/theme";
function Routes() {
  const { profile, busy } = useSession();
  const { c } = useTheme();
  if (busy)
    return (
      <View
        style={{ flex: 1, justifyContent: "center", backgroundColor: c.bg }}
      >
        <ActivityIndicator color={c.primary} />
      </View>
    );
  return (
    <Stack screenOptions={{ headerShown: false }}>
      <Stack.Protected guard={!!profile}>
        <Stack.Screen name="(parent)" />
      </Stack.Protected>
      <Stack.Protected guard={!profile}>
        <Stack.Screen name="login" />
      </Stack.Protected>
    </Stack>
  );
}
export default function Root() {
  return (
    <ThemeProvider>
      <SessionProvider>
        <Routes />
      </SessionProvider>
    </ThemeProvider>
  );
}
