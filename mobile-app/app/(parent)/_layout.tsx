import { Stack } from "expo-router";
import { DeviceProvider } from "../../src/devices";
import { useTheme } from "../../src/theme";
export default function Parent() {
  const { c } = useTheme();
  return (
    <DeviceProvider>
      <Stack
        screenOptions={{
          headerStyle: { backgroundColor: c.card },
          headerTintColor: c.primary,
          title: "TVMonitoring",
          headerBackTitle: "Quay lại",
          contentStyle: { backgroundColor: c.bg },
        }}
      >
        <Stack.Screen name="(tabs)" options={{ headerShown: false }} />
      </Stack>
    </DeviceProvider>
  );
}
