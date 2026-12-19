import test from "node:test";
import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import axios, { AxiosError } from "axios";

// Run the native client's interceptors with an in-process transport only.
globalThis.__DEV__ = true;
process.env.EXPO_PUBLIC_API_BASE_URL = "https://unit.invalid";
const hooks = registerHooks({
  resolve(name, context, next) {
    return next(name === "../utils/rules" ? name + ".ts" : name, context);
  },
});
let handle;
axios.defaults.adapter = (config) => handle(config);
const { api, authorize, statusOf } = await import("../src/services/api.ts");
hooks.deregister();
const signal = new AbortController().signal;
const failure = (config, status) =>
  new AxiosError(
    "fixture",
    "ERR_BAD_REQUEST",
    config,
    undefined,
    status ? { status, config } : undefined,
  );

test("401 của phiên hiện hành đăng xuất, lỗi mạng không đăng xuất", async () => {
  let count = 0;
  authorize("unit-A", () => {
    count++;
    authorize();
  });
  handle = async (config) => {
    assert.equal(config.headers.Authorization, "Bearer unit-A");
    throw failure(config);
  };
  await assert.rejects(api.me(signal));
  assert.equal(count, 0);
  handle = async (config) => {
    throw failure(config, 401);
  };
  await assert.rejects(api.me(signal));
  assert.equal(count, 1);
  await assert.rejects(api.devices(signal), (e) => axios.isCancel(e));
});
test("401 đến muộn không xóa phiên mới", async () => {
  let count = 0;
  authorize("old", () => count++);
  handle = async (config) => {
    authorize("new", () => count++);
    throw failure(config, 401);
  };
  await assert.rejects(api.devices(signal));
  assert.equal(count, 0);
});
test("Đăng nhập không gửi token hiện có", async () => {
  authorize("unit");
  handle = async (config) => {
    assert.equal(config.headers.Authorization, undefined);
    return { data: { expiresIn: 3600 }, config, status: 200 };
  };
  assert.equal(
    (
      await api.login(
        { email: "tester@example.invalid", password: "fixture" },
        signal,
      )
    ).expiresIn,
    3600,
  );
});
test("INT01 PUT và DELETE gửi đúng version, không retry khi conflict", async () => {
  authorize("unit");
  let calls = 0;
  handle = async (config) => {
    calls++;
    assert.equal(config.url, "/devices/12/policies/25");
    assert.equal(
      config.method === "put"
        ? JSON.parse(config.data).expectedVersion
        : config.params.expectedVersion,
      7,
    );
    throw failure(config, 409);
  };
  const p = { id: 25, version: 7 };
  await assert.rejects(
    api.edit(12, p, { enabled: false, expectedVersion: p.version }, signal),
    (e) => statusOf(e) === 409,
  );
  await assert.rejects(api.remove(12, p, signal), (e) => statusOf(e) === 409);
  assert.equal(calls, 2);
});
test("Phân trang phát hiện thay đổi revision và hủy request", async () => {
  authorize("unit");
  let calls = 0;
  handle = async (config) => {
    calls++;
    const page = config.params.page;
    return {
      data: {
        items: [{ id: page }],
        policyRevision: page + 1,
        hasNext: page === 0,
      },
      config,
      status: 200,
    };
  };
  await assert.rejects(api.policies(12, signal), /Snapshot changed/);
  const ctrl = new AbortController();
  ctrl.abort();
  await assert.rejects(api.policies(12, ctrl.signal), (e) => axios.isCancel(e));
  assert.equal(calls, 2);
});
