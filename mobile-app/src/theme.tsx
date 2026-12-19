import { createContext, useContext, useState, type ReactNode } from "react";
import { useColorScheme } from "react-native";
import { StatusBar } from "expo-status-bar";
const light = {
  bg: "#F3F5FB",
  card: "#FFFFFF",
  text: "#142044",
  muted: "#53617E",
  primary: "#4945D5",
  soft: "#EBEBFF",
  border: "#DDE2EF",
  good: "#047357",
  bad: "#B32545",
};
const dark = {
  bg: "#0B1121",
  card: "#151F35",
  text: "#F1F5FF",
  muted: "#B1BBD3",
  primary: "#ABA9FF",
  soft: "#252950",
  border: "#34415B",
  good: "#5BE3BE",
  bad: "#FF93A7",
};
type Mode = "Hệ thống" | "Sáng" | "Tối";
const Theme = createContext({
  c: light,
  mode: "Hệ thống" as Mode,
  setMode: (_mode: Mode) => {},
  night: false,
});
export const useTheme = () => useContext(Theme);
export function ThemeProvider({ children }: { children: ReactNode }) {
  const [mode, setMode] = useState<Mode>("Hệ thống");
  const scheme = useColorScheme();
  const night = mode === "Tối" || (mode === "Hệ thống" && scheme === "dark");
  return (
    <Theme.Provider value={{ c: night ? dark : light, mode, setMode, night }}>
      <StatusBar style={night ? "light" : "dark"} />
      {children}
    </Theme.Provider>
  );
}
