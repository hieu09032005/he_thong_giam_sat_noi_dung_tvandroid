import { useState } from "react";
import { ScrollView, View } from "react-native";
import { useTheme } from "./theme";
import { useDevices, Choose } from "./devices";
import {
  Page,
  Button,
  Label,
  Card,
  Empty,
  Row,
  Pager,
  State,
  Input,
  Choice,
  Badge,
} from "./ui";
import { api } from "./services/api";
import { useLoad } from "./hooks";
import { localDay, validDates, duration, when } from "./utils/rules";
import { getViolationTypeLabel } from "./utils/policies";
type Range = { from: string; to: string };
const range = (days: number) => ({ from: localDay(1 - days), to: localDay() });
export function Reports({ events = false }: { events?: boolean }) {
  const list = useDevices();
  return (
    <Page
      title={events ? "Lịch sử vi phạm" : "Thống kê sử dụng"}
      load={list}
      top={!events}
    >
      <Choose>{(id) => <Period id={id} events={events} />}</Choose>
    </Page>
  );
}
function Period({ id, events }: { id: number; events: boolean }) {
  const [dates, set] = useState(() => range(7));
  const [draft, change] = useState(dates);
  const [custom, toggle] = useState(false);
  const apply = (v: Range) => {
    set(v);
    change(v);
    toggle(false);
  };
  return (
    <>
      <Row>
        <Button title="Hôm nay" onPress={() => apply(range(1))} />
        <Button title="7 ngày" onPress={() => apply(range(7))} />
        <Button title="Tùy chọn" onPress={() => toggle(!custom)} />
      </Row>
      {custom && (
        <Card>
          <Input
            label="Từ ngày (YYYY-MM-DD)"
            value={draft.from}
            onChangeText={(from) => change({ ...draft, from })}
          />
          <Input
            label="Đến ngày (YYYY-MM-DD)"
            value={draft.to}
            onChangeText={(to) => change({ ...draft, to })}
          />
          <Label tone="muted">
            Chọn tối đa 31 ngày, gồm cả hai ngày đầu và cuối.
          </Label>
          <Button
            primary
            title="Áp dụng"
            disabled={!validDates(draft.from, draft.to)}
            onPress={() => apply(draft)}
          />
        </Card>
      )}
      <Label tone="muted">
        {dates.from} → {dates.to} · Theo ngày trên TV
      </Label>
      <View key={dates.from + dates.to} style={{ gap: 14 }}>
        {events ? (
          <Events id={id} dates={dates} />
        ) : (
          <Usage id={id} dates={dates} />
        )}
      </View>
    </>
  );
}
function Usage({ id, dates }: { id: number; dates: Range }) {
  const q = useLoad(JSON.stringify([id, dates]), (s) =>
    api.usage(id, dates, s),
  );
  const [page, set] = useState(0);
  const [app, choose] = useState("");
  const [rank, move] = useState(0);
  const { c } = useTheme();
  if (!q.data) return <State load={q} />;
  const [summary, { items }] = q.data;
  if (!items.length && !summary.applications.length)
    return <Empty text="Không có bản ghi sử dụng trong khoảng này." />;
  const daily = new Map<string, number>();
  for (const r of items)
    daily.set(
      r.usageDate,
      (daily.get(r.usageDate) ?? 0) + r.totalForegroundMillis,
    );
  const peak = Math.max(1, ...daily.values());
  const sorted = [...summary.applications].sort(
    (a, b) => b.totalForegroundMillis - a.totalForegroundMillis,
  );
  const records = items.filter((r) => !app || r.packageName === app);
  return (
    <>
      <Card>
        <Label tone="muted">Tổng thời gian ghi nhận</Label>
        <Label size={26} bold tone="primary">
          {duration(summary.totalObservedForegroundMillis)}
        </Label>
        <Row>
          <Badge>{summary.totalObservedLaunchCount} lượt mở</Badge>
          <Badge>{sorted.length} ứng dụng</Badge>
        </Row>
      </Card>
      <Card>
        <Label bold>Thời lượng theo ngày có dữ liệu</Label>
        <ScrollView horizontal>
          {Array.from(daily)
            .sort(([a], [b]) => a.localeCompare(b))
            .map(([day, ms]) => (
              <View
                key={day}
                style={{
                  alignItems: "center",
                  justifyContent: "flex-end",
                  gap: 6,
                  padding: 7,
                  minWidth: 80,
                }}
              >
                <Label size={12}>{duration(ms)}</Label>
                <View
                  style={{
                    width: 32,
                    borderRadius: 8,
                    backgroundColor: c.primary,
                    height: Math.round((120 * ms) / peak),
                  }}
                />
                <Label size={13} tone="muted">
                  {day.slice(5)}
                </Label>
              </View>
            ))}
        </ScrollView>
      </Card>
      <Label bold size={19}>
        Ứng dụng dùng nhiều nhất
      </Label>
      {sorted.slice(rank * 10, rank * 10 + 10).map((r, i) => (
        <Card key={r.packageName}>
          <Label bold>
            {rank * 10 + i + 1}. {r.appName || r.packageName}
          </Label>
          <Label>
            {duration(r.totalForegroundMillis)} · {r.launchCount} lượt mở
          </Label>
          <Button
            title="Xem theo ngày"
            onPress={() => {
              choose(r.packageName);
              set(0);
            }}
          />
        </Card>
      ))}
      <Pager page={rank} next={sorted.length > (rank + 1) * 10} change={move} />
      <Label bold size={19}>
        Chi tiết theo ngày
      </Label>
      {!!app && (
        <Button
          title="Tất cả ứng dụng"
          onPress={() => {
            choose("");
            set(0);
          }}
        />
      )}
      {records.slice(page * 15, page * 15 + 15).map((r) => (
        <Card key={r.usageDate + r.packageName}>
          <Label bold>{r.appName || r.packageName}</Label>
          <Label tone="muted">
            {r.packageName} · {r.usageDate}
          </Label>
          <Label>
            {duration(r.totalForegroundMillis)} · {r.launchCount} lượt mở
          </Label>
        </Card>
      ))}
      <Pager page={page} next={records.length > (page + 1) * 15} change={set} />
    </>
  );
}
function Events({ id, dates }: { id: number; dates: Range }) {
  const [page, set] = useState(0);
  const [pkg, select] = useState("");
  const [input, change] = useState("");
  const [filter, choose] = useState("Tất cả");
  const violationType =
    filter === "Tất cả"
      ? undefined
      : filter === "Đạt giới hạn"
        ? "LIMIT_REACHED"
        : "RESTRICTED";
  const params = {
    ...dates,
    packageName: pkg || undefined,
    violationType,
    page,
    size: 15,
  };
  const q = useLoad(JSON.stringify([id, params]), (s) =>
    api.violations(id, params, s),
  );
  return (
    <>
      <Choice
        items={["Tất cả", "Đạt giới hạn", "Bị hạn chế"]}
        value={filter}
        onChange={(v) => {
          choose(v);
          set(0);
        }}
      />
      <Input
        label="Mã ứng dụng chính xác (để trống cho tất cả)"
        value={input}
        onChangeText={change}
      />
      <Button
        title="Lọc ứng dụng"
        onPress={() => {
          select(input.trim());
          set(0);
        }}
      />
      <Label tone="muted">
        Vi phạm ghi nhận trên TV chưa xác nhận ứng dụng đã bị khóa thành công.
      </Label>
      <State load={q} />
      {q.data?.items.length === 0 && <Empty />}
      {q.data?.items.map((r) => (
        <Card key={r.id}>
          <Badge>{getViolationTypeLabel(r.violationType)}</Badge>
          <Label bold>{r.appName || r.packageName}</Label>
          <Label tone="muted">{r.packageName}</Label>
          <Label>
            {when(r.occurredAt)} · Ngày TV {r.usageDate}
          </Label>
          <Label>
            Ghi nhận {duration(r.observedUsageMillis)}
            {r.dailyLimitMinutes != null
              ? " / " + r.dailyLimitMinutes + " phút"
              : ""}
          </Label>
          <Label tone="muted">
            Phiên bản chính sách {r.policyVersion} · Máy chủ nhận{" "}
            {when(r.receivedAt)}
          </Label>
          <Button
            title="Chỉ ứng dụng này"
            onPress={() => {
              change(r.packageName);
              select(r.packageName);
              set(0);
            }}
          />
        </Card>
      ))}
      {q.data && <Pager page={page} next={q.data.hasNext} change={set} />}
    </>
  );
}
