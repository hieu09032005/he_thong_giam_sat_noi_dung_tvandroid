import { type ReactNode } from "react";
import {
  ActivityIndicator,
  KeyboardAvoidingView,
  Platform,
  Pressable,
  RefreshControl,
  ScrollView,
  Text,
  TextInput,
  View,
  type TextInputProps,
} from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";
import { Ionicons } from "@expo/vector-icons";
import { useTheme } from "./theme";

type Children = { children: ReactNode };
export function Label({
  children,
  size = 15,
  tone = "text",
  bold = false,
}: Children & {
  size?: number;
  tone?: "text" | "muted" | "primary" | "good" | "bad";
  bold?: boolean;
}) {
  const { c } = useTheme();
  return (
    <Text
      style={{
        fontSize: size,
        color: c[tone],
        fontWeight: bold ? "700" : "400",
        lineHeight: Math.round(size * 1.38),
        flexShrink: 1,
      }}
    >
      {children}
    </Text>
  );
}
export const Row = ({ children }: Children) => (
  <View
    style={{
      flexDirection: "row",
      alignItems: "center",
      flexWrap: "wrap",
      gap: 9,
    }}
  >
    {children}
  </View>
);
export function Card({ children }: Children) {
  const { c } = useTheme();
  return (
    <View
      style={{
        backgroundColor: c.card,
        borderRadius: 20,
        padding: 17,
        gap: 10,
        borderWidth: 1,
        borderColor: c.border,
      }}
    >
      {children}
    </View>
  );
}
export function Badge({ children, ok = false }: Children & { ok?: boolean }) {
  const { c } = useTheme();
  return (
    <View
      style={{
        alignSelf: "flex-start",
        paddingHorizontal: 11,
        paddingVertical: 5,
        backgroundColor: ok ? c.good + "17" : c.soft,
        borderRadius: 30,
      }}
    >
      <Label size={13} bold tone={ok ? "good" : "primary"}>
        {children}
      </Label>
    </View>
  );
}
export function Button({
  title,
  onPress,
  primary,
  danger,
  disabled,
  icon,
}: {
  title: string;
  onPress: () => void;
  primary?: boolean;
  danger?: boolean;
  disabled?: boolean;
  icon?: React.ComponentProps<typeof Ionicons>["name"];
}) {
  const { c } = useTheme();
  const color = primary ? "white" : danger ? c.bad : c.primary;
  return (
    <Pressable
      accessibilityRole="button"
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => ({
        backgroundColor: primary ? "#4945D5" : danger ? c.bad + "16" : c.soft,
        minHeight: 46,
        paddingHorizontal: 15,
        paddingVertical: 10,
        flexDirection: "row",
        alignItems: "center",
        justifyContent: "center",
        gap: 7,
        borderRadius: 14,
        opacity: disabled ? 0.48 : pressed ? 0.72 : 1,
      })}
    >
      {icon && <Ionicons name={icon} size={19} color={color} />}
      <Text style={{ color, fontWeight: "700", fontSize: 15, flexShrink: 1 }}>
        {title}
      </Text>
    </Pressable>
  );
}
export function Input({ label, ...props }: TextInputProps & { label: string }) {
  const { c } = useTheme();
  return (
    <View style={{ gap: 5, flexGrow: 1 }}>
      <Label size={13} bold tone="muted">
        {label}
      </Label>
      <TextInput
        accessibilityLabel={label}
        placeholderTextColor={c.muted}
        autoCapitalize="none"
        autoCorrect={false}
        style={{
          color: c.text,
          borderColor: c.border,
          borderWidth: 1,
          borderRadius: 13,
          backgroundColor: c.card,
          minHeight: 50,
          paddingHorizontal: 14,
          fontSize: 16,
        }}
        {...props}
      />
    </View>
  );
}
export function Choice<T extends string>({
  items,
  value,
  onChange,
}: {
  items: readonly T[];
  value: T;
  onChange: (v: T) => void;
}) {
  return (
    <Row>
      {items.map((v) => (
        <Button
          key={v}
          title={v}
          primary={value === v}
          onPress={() => onChange(v)}
        />
      ))}
    </Row>
  );
}
export type Load = { loading: boolean; error?: string; reload: () => void };
export function State({ load }: { load: Load }) {
  const { c } = useTheme();
  return load.error ? (
    <Card>
      <Label tone="bad">{load.error}</Label>
      <Button title="Thử lại" onPress={load.reload} />
    </Card>
  ) : load.loading ? (
    <ActivityIndicator color={c.primary} size="large" />
  ) : null;
}
export function Page({
  title,
  children,
  load,
  top = false,
}: Children & { title: string; load?: Load; top?: boolean }) {
  const { c } = useTheme();
  return (
    <SafeAreaView
      style={{ flex: 1, backgroundColor: c.bg }}
      edges={top ? ["top", "left", "right"] : ["left", "right", "bottom"]}
    >
      <KeyboardAvoidingView
        style={{ flex: 1 }}
        behavior={Platform.OS === "ios" ? "padding" : undefined}
      >
        <ScrollView
          keyboardShouldPersistTaps="handled"
          refreshControl={
            load ? (
              <RefreshControl
                refreshing={load.loading}
                onRefresh={load.reload}
                tintColor={c.primary}
              />
            ) : undefined
          }
          contentContainerStyle={{
            padding: 18,
            gap: 15,
            paddingBottom: 52,
            maxWidth: 720,
            width: "100%",
            alignSelf: "center",
          }}
        >
          <Label size={27} bold>
            {title}
          </Label>
          {load && <State load={load} />}
          {children}
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}
export function Empty({ text = "Chưa có dữ liệu." }: { text?: string }) {
  return (
    <Card>
      <Label tone="muted">{text}</Label>
    </Card>
  );
}
export function Pager({
  page,
  next,
  change,
}: {
  page: number;
  next: boolean;
  change: (n: number) => void;
}) {
  return page || next ? (
    <Row>
      <Button title="Trước" disabled={!page} onPress={() => change(page - 1)} />
      <Label>Trang {page + 1}</Label>
      <Button title="Sau" disabled={!next} onPress={() => change(page + 1)} />
    </Row>
  ) : null;
}
