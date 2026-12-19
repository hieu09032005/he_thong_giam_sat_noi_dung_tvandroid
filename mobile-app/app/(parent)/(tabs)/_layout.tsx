import { Tabs } from "expo-router";
import { Ionicons } from "@expo/vector-icons";
import { useTheme } from "../../../src/theme";
const tabs = [
  ["index", "Tổng quan", "grid-outline"],
  ["devices", "Thiết bị", "tv-outline"],
  ["usage", "Thống kê", "stats-chart-outline"],
  ["policies", "Chính sách", "shield-checkmark-outline"],
] as const;
export default function MainTabs() {
  const { c } = useTheme();
  return (
    <Tabs
      screenOptions={{
        headerShown: false,
        tabBarStyle: { backgroundColor: c.card, borderTopColor: c.border },
        tabBarActiveTintColor: c.primary,
        tabBarInactiveTintColor: c.muted,
      }}
    >
      {tabs.map(([name, title, icon]) => (
        <Tabs.Screen
          key={name}
          name={name}
          options={{
            title,
            tabBarIcon: ({ color, size }) => (
              <Ionicons
                name={icon}
                color={typeof color === "string" ? color : c.primary}
                size={size}
              />
            ),
          }}
        />
      ))}
    </Tabs>
  );
}
