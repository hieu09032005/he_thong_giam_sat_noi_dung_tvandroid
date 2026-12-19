import { test } from "node:test";
import assert from "node:assert/strict";
import {
  origin,
  validate,
  expired,
  errorText,
  policyConflict,
  validLimit,
  validDates,
  duration,
} from "../src/utils/rules.ts";
import { isDeviceRecentlyConnected } from "../src/utils/deviceStatus.ts";
import { isProtectedPackage } from "../src/utils/policies.ts";

test("HTTPS bắt buộc khi phát hành và URL không chứa thông tin xác thực", () => {
  assert.equal(origin("http://10.0.2.2:8080", false), null);
  assert.equal(origin("http://10.0.2.2:8080", true), "http://10.0.2.2:8080");
  assert.equal(origin("https://test.example/", false), "https://test.example");
  assert.equal(origin("https://a:b@test.example", true), null);
});
test("Giới hạn mật khẩu tính theo byte UTF-8 và code point", () => {
  const email = "parent@example.test";
  assert.equal(validate(email, "ấ".repeat(24), "Tên"), undefined);
  assert.ok(validate(email, "ấ".repeat(25), "Tên"));
  assert.ok(validate(email, "😊".repeat(7), "Tên"));
  assert.ok(validate(email, "12345678", "  "));
  assert.ok(validate("invalid", "12345678"));
});
test("Hết phiên theo thời hạn, không theo lỗi mạng", () => {
  assert.equal(expired(1000, 999), false);
  assert.equal(expired(1000, 1000), true);
  assert.equal(expired(NaN), true);
  assert.notEqual(errorText(), errorText(401));
});
test("Ngày hợp lệ và tối đa 31 ngày tính cả hai đầu", () => {
  assert.ok(validDates("2024-02-29", "2024-03-30"));
  assert.ok(!validDates("2024-02-29", "2024-03-31"));
  assert.ok(!validDates("2025-02-29", "2025-03-01"));
  assert.ok(!validDates("2025-12-02", "2025-12-01"));
});
test("Không đánh đồng giá trị 0 với thiếu dữ liệu", () => {
  assert.equal(duration(0), "0 giây");
  assert.equal(duration(3661000), "1 giờ 1 phút 1 giây");
});
test("Ngưỡng kết nối 120 giây giống Web", () => {
  assert.equal(isDeviceRecentlyConnected(null), false);
  assert.ok(isDeviceRecentlyConnected("1970-01-01T00:00:00Z", 120000));
  assert.ok(!isDeviceRecentlyConnected("1970-01-01T00:00:00Z", 120001));
});
test("INT01 giới hạn và package được bảo vệ", () => {
  assert.ok(validLimit("1") && validLimit("1440"));
  for (const bad of ["-1", "0", "1.5", "1441", "1e2"])
    assert.ok(!validLimit(bad));
  assert.ok(isProtectedPackage("com.tvmonitoring.agent"));
  assert.ok(isProtectedPackage("com.android.tv.settings"));
  assert.ok(!isProtectedPackage("com.example.video"));
});
test("Chỉ 409 được phân loại là xung đột", () => {
  for (const status of [400, 401, 403, 404, 409, 422, 429, 500, 503]) {
    assert.equal(policyConflict(status), status === 409);
    assert.notEqual(errorText(status), errorText());
  }
  assert.equal(policyConflict(undefined), false);
});
