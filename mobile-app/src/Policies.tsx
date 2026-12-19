import { useState } from "react";
import { Alert } from "react-native";
import { api, message, statusOf } from "./services/api";
import { useLoad, useAction } from "./hooks";
import { Choose, useDevices } from "./devices";
import {
  Label,
  Row,
  Page,
  Card,
  Button,
  Badge,
  Choice,
  Input,
  Empty,
  Pager,
  State,
} from "./ui";
import { when, validLimit, policyConflict, policyNotice } from "./utils/rules";
import {
  isProtectedPackage,
  getPolicyTypeLabel,
  ANDROID_PACKAGE_REGEX,
} from "./utils/policies";
import type {
  ApplicationResponse,
  PolicyResponse,
  CreatePolicyRequest,
} from "./types/api";
import { router } from "expo-router";

type Draft = { pkg: string; policy?: PolicyResponse };
function Editor({
  draft,
  busy,
  save,
  cancel,
}: {
  draft: Draft;
  busy: boolean;
  save: (v: CreatePolicyRequest) => void;
  cancel: () => void;
}) {
  const [daily, change] = useState(
    draft.policy?.policyType !== "ALWAYS_RESTRICTED",
  );
  const [minutes, set] = useState(
    String(draft.policy?.dailyLimitMinutes ?? 60),
  );
  const [enabled, toggle] = useState(draft.policy?.enabled ?? true);
  const invalid = daily && !validLimit(minutes);
  return (
    <Card>
      <Label bold size={20}>
        {draft.policy ? "Chỉnh sửa" : "Tạo chính sách"}
      </Label>
      <Label>{draft.pkg}</Label>
      <Choice
        items={["Giới hạn mỗi ngày", "Luôn hạn chế"] as const}
        value={daily ? "Giới hạn mỗi ngày" : "Luôn hạn chế"}
        onChange={(v) => change(v === "Giới hạn mỗi ngày")}
      />
      {daily && (
        <Input
          label="Số phút mỗi ngày"
          keyboardType="number-pad"
          value={minutes}
          onChangeText={set}
        />
      )}
      {invalid && <Label tone="bad">Nhập số nguyên từ 1 đến 1440 phút.</Label>}
      <Choice
        items={["Bật", "Tắt"] as const}
        value={enabled ? "Bật" : "Tắt"}
        onChange={(v) => toggle(v === "Bật")}
      />
      <Button
        primary
        title={busy ? "Đang lưu…" : "Lưu chính sách"}
        disabled={busy || invalid}
        onPress={() =>
          save({
            packageName: draft.pkg,
            enabled,
            policyType: daily ? "DAILY_TIME_LIMIT" : "ALWAYS_RESTRICTED",
            dailyLimitMinutes: daily ? Number(minutes) : null,
          })
        }
      />
      <Button disabled={busy} title="Hủy" onPress={cancel} />
    </Card>
  );
}
const eligible = (a: ApplicationResponse) =>
  a.isPresent &&
  !isProtectedPackage(a.packageName) &&
  ANDROID_PACKAGE_REGEX.test(a.packageName);
export function Inventory({ apps = false }: { apps?: boolean }) {
  const list = useDevices();
  return (
    <Page top={!apps} title={apps ? "Ứng dụng" : "Chính sách"} load={list}>
      <Choose>{(id) => <Contents id={id} inventory={apps} />}</Choose>
    </Page>
  );
}
function Contents({ id, inventory }: { id: number; inventory: boolean }) {
  const q = useLoad(String(id), async (s) => {
    const [apps, policies] = await Promise.all([
      api.apps(id, s),
      api.policies(id, s),
    ]);
    return { apps, ...policies };
  });
  const [adding, add] = useState(false);
  const [draft, edit] = useState<Draft>();
  const [search, find] = useState("");
  const [filter, setFilter] = useState("Tất cả");
  const [page, go] = useState(0);
  const { busy, run } = useAction();
  function reset() {
    edit(undefined);
    add(false);
    find("");
    setFilter("Tất cả");
    go(0);
  }
  function mutate(send: (s: AbortSignal) => Promise<unknown>) {
    run(
      send,
      () => {
        reset();
        q.reload();
        Alert.alert(policyNotice);
      },
      (e) => {
        const status = statusOf(e);
        reset();
        q.reload();
        Alert.alert(
          policyConflict(status)
            ? "Chính sách đã được thay đổi trên TV hoặc nền tảng khác. Hãy kiểm tra dữ liệu mới trước khi thao tác lại."
            : !status || status >= 500
              ? "Chưa xác định được kết quả lưu. Kiểm tra lại danh sách trước khi thử lại."
              : message(e),
        );
      },
    );
  }
  function save(v: CreatePolicyRequest, p?: PolicyResponse) {
    if (!p) return mutate((s) => api.create(id, v, s));
    const { policyType, dailyLimitMinutes, enabled } = v;
    mutate((s) =>
      api.edit(
        id,
        p,
        {
          policyType,
          dailyLimitMinutes,
          enabled,
          expectedVersion: p.version,
        },
        s,
      ),
    );
  }
  if (!q.data) return <State load={q} />;
  if (draft)
    return (
      <Editor
        draft={draft}
        busy={busy}
        save={(v) => save(v, draft.policy)}
        cancel={() => edit(undefined)}
      />
    );
  const { apps, items, revision } = q.data;
  const names = new Map(apps.map((a) => [a.packageName, a.appName]));
  const existing = new Set(items.map((p) => p.packageName));
  const match = (pkg: string) =>
    [pkg, names.get(pkg)].some((t) =>
      t?.toLowerCase().includes(search.trim().toLowerCase()),
    );
  const appList = apps.filter(
    (a) =>
      match(a.packageName) &&
      (!adding || (eligible(a) && !existing.has(a.packageName))) &&
      (filter === "Tất cả" ||
        (filter === "Hệ thống" && a.isSystemApp === true) ||
        (filter === "Người dùng" && a.isSystemApp === false) ||
        (filter === "Vắng mặt" && !a.isPresent) ||
        (filter === "Hiện có" && a.isPresent)),
  );
  const rules = items.filter(
    (p) =>
      match(p.packageName) &&
      (filter === "Tất cả" ||
        (filter === "Đang bật" && p.enabled) ||
        (filter === "Đã tắt" && !p.enabled) ||
        filter === getPolicyTypeLabel(p.policyType)),
  );
  const showApps = inventory || adding;
  const count = showApps ? appList.length : rules.length;
  const start = page * 15;
  return (
    <>
      <Row>
        <Button
          title="Tải lại"
          disabled={busy}
          onPress={() => {
            reset();
            q.reload();
          }}
        />
        {!inventory && (
          <>
            <Button
              primary
              title={adding ? "Quay lại" : "Tạo chính sách"}
              disabled={busy}
              onPress={() => {
                reset();
                add(!adding);
              }}
            />
            <Button
              title="Vi phạm"
              onPress={() => router.push("/violations")}
            />
          </>
        )}
      </Row>
      <Label tone="muted">
        {adding
          ? "Chọn ứng dụng đang có trên TV và chưa có chính sách."
          : inventory
            ? "Vắng mặt trong danh sách gần nhất chưa xác nhận ứng dụng đã bị gỡ."
            : "Bản cập nhật " +
              revision +
              " · TV nhận thay đổi khi đồng bộ thành công."}
      </Label>
      <Input
        label="Tìm theo tên hoặc mã ứng dụng"
        value={search}
        onChangeText={(v) => {
          find(v);
          go(0);
        }}
      />
      <Choice
        items={
          showApps
            ? ["Tất cả", "Hệ thống", "Người dùng", "Hiện có", "Vắng mặt"]
            : [
                "Tất cả",
                "Đang bật",
                "Đã tắt",
                getPolicyTypeLabel("DAILY_TIME_LIMIT"),
                getPolicyTypeLabel("ALWAYS_RESTRICTED"),
              ]
        }
        value={filter}
        onChange={(v) => {
          setFilter(v);
          go(0);
        }}
      />
      {count === 0 && <Empty text="Không có kết quả phù hợp." />}
      {showApps
        ? appList.slice(start, start + 15).map((a) => (
            <Card key={a.packageName}>
              <Label bold size={18}>
                {a.appName || a.packageName}
              </Label>
              <Label tone="muted">{a.packageName}</Label>
              <Row>
                <Badge ok={a.isPresent}>
                  {a.isPresent ? "Hiện có" : "Vắng mặt"}
                </Badge>
                <Label>
                  {a.isSystemApp == null
                    ? "Chưa rõ nguồn"
                    : a.isSystemApp
                      ? "Hệ thống"
                      : "Người dùng"}{" "}
                  ·{" "}
                  {a.isEnabled == null
                    ? "Chưa rõ trạng thái"
                    : a.isEnabled
                      ? "Đang bật"
                      : "Đã tắt"}
                </Label>
              </Row>
              <Label>
                Phiên bản {a.versionName ?? "—"} · Mã {a.versionCode ?? "—"}
              </Label>
              <Label tone="muted">
                Cài đặt · {when(a.firstInstallAt)}
                {"\n"}Cập nhật · {when(a.lastUpdateAt)}
              </Label>
              {eligible(a) && !existing.has(a.packageName) && (
                <Button
                  title="Tạo chính sách"
                  disabled={busy || items.length >= 500}
                  onPress={() => edit({ pkg: a.packageName })}
                />
              )}
              {existing.has(a.packageName) && <Badge>Đã có chính sách</Badge>}
            </Card>
          ))
        : rules.slice(start, start + 15).map((p) => (
            <Card key={p.id}>
              <Label bold size={18}>
                {names.get(p.packageName) || p.packageName}
              </Label>
              <Label tone="muted">{p.packageName}</Label>
              <Badge ok={p.enabled}>
                {p.enabled ? "Đang bật" : "Đã tắt"} · Phiên bản {p.version}
              </Badge>
              <Label>
                {getPolicyTypeLabel(p.policyType)}{" "}
                {p.dailyLimitMinutes != null
                  ? p.dailyLimitMinutes + " phút"
                  : ""}
              </Label>
              <Row>
                <Button
                  title="Sửa"
                  disabled={busy}
                  onPress={() => edit({ pkg: p.packageName, policy: p })}
                />
                <Button
                  disabled={busy}
                  title={p.enabled ? "Tắt" : "Bật"}
                  onPress={() => save({ ...p, enabled: !p.enabled }, p)}
                />
                <Button
                  disabled={busy}
                  danger
                  title="Xóa"
                  onPress={() =>
                    Alert.alert(
                      "Xóa chính sách?",
                      p.packageName +
                        " · TV nhận thay đổi trong lần đồng bộ tiếp theo.",
                      [
                        { text: "Hủy", style: "cancel" },
                        {
                          text: "Xóa",
                          style: "destructive",
                          onPress: () => mutate((s) => api.remove(id, p, s)),
                        },
                      ],
                    )
                  }
                />
              </Row>
            </Card>
          ))}
      <Pager page={page} next={count > start + 15} change={go} />
    </>
  );
}
