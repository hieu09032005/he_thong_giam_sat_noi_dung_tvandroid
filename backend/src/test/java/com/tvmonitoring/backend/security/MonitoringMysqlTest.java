package com.tvmonitoring.backend.security;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "BE03_TEST_DB_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:(?!3306/)[0-9]{1,5}/tvmonitoring_be03_test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MonitoringMysqlTest {
    private static final String PASSWORD = "FixturePassword123!";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("BE03_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("BE03_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("BE03_TEST_DB_PASSWORD"));
        registry.add("tvmonitoring.security.jwt-secret", MonitoringMysqlTest::secret);
        registry.add("tvmonitoring.security.pairing-secret", MonitoringMysqlTest::secret);
    }

    @Test
    void utcFieldsRoundTripWithoutMovingAgentDay() throws Exception {
        String parent = token("utc-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode pair = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "UTC TV"), 201);
        long id = pair.get("deviceId").asLong();
        String instant = "2026-12-17T18:00:00.123456Z";
        String day = "2026-12-18";
        call("POST", "/api/v1/devices/me/sync", text(pair, "deviceToken"), Map.of("dailyUsage",
                java.util.List.of(Map.of("packageName", "com.example.utc", "usageDate", day,
                        "totalForegroundMillis", 1200, "launchCount", 1, "lastUsedAt", instant,
                        "sourceUpdatedAt", instant))), 200);
        assertEquals("2026-12-17 18:00:00.123456", jdbc.queryForObject(
                "SELECT CAST(last_used_at AS CHAR) FROM daily_app_usage WHERE device_id=?", String.class, id));
        assertEquals("+00:00", jdbc.queryForObject("SELECT @@session.time_zone", String.class));
        JsonNode row = call("GET", "/api/v1/devices/" + id + "/usage?from=" + day + "&to=" + day,
                parent, null, 200).get("items").get(0);
        assertEquals(day, text(row, "usageDate"));
        assertEquals(instant, text(row, "lastUsedAt"));
    }

    @Test
    void syncIsIdempotentOrderedOwnedAndLifecycleSafe() throws Exception {
        String first = token("first-" + UUID.randomUUID() + "@example.test");
        String second = token("second-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", first, null, 201), "pairingCode");
        String agent = UUID.randomUUID().toString();
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", agent, "deviceName", "Test TV"), 201);
        long id = paired.get("deviceId").asLong();
        String deviceToken = text(paired, "deviceToken");
        String captured = "2026-12-17T08:00:00Z";
        Map<String, Object> snapshot = Map.of(
                "deviceInfo", Map.of("capturedAt", captured, "manufacturer", "Google", "model", "TV",
                        "androidVersion", "16", "sdkInt", 36, "screenWidth", 1920, "screenHeight", 1080),
                "applicationInventory", Map.of("capturedAt", captured, "applications", java.util.List.of(
                        Map.of("packageName", "com.example.tv", "appName", "Example", "versionCode", 1,
                                "isSystemApp", false, "isEnabled", true))),
                "dailyUsage", java.util.List.of(Map.of("packageName", "com.example.tv", "usageDate", "2026-12-17",
                        "totalForegroundMillis", 1200000, "launchCount", 3,
                        "sourceUpdatedAt", captured)));
        JsonNode synced = call("POST", "/api/v1/devices/me/sync", deviceToken, snapshot, 200);
        assertEquals(id, synced.get("deviceId").asLong());
        call("POST", "/api/v1/devices/me/sync", deviceToken, snapshot, 200);
        JsonNode usage = call("GET", "/api/v1/devices/" + id + "/usage?from=2026-12-17&to=2026-12-17", first, null, 200);
        assertEquals(1_200_000, usage.get("items").get(0).get("totalForegroundMillis").asLong());
        assertEquals(3, usage.get("items").get(0).get("launchCount").asLong());
        JsonNode stale = call("POST", "/api/v1/devices/me/sync", deviceToken, Map.of("dailyUsage", java.util.List.of(
                Map.of("packageName", "com.example.tv", "usageDate", "2026-12-17",
                        "totalForegroundMillis", 100, "launchCount", 1,
                        "sourceUpdatedAt", "2026-12-17T07:00:00Z"))), 200);
        assertEquals("SYNCED", text(stale, "status"));
        JsonNode summary = call("GET", "/api/v1/devices/" + id + "/usage/summary?from=2026-12-17&to=2026-12-17", first, null, 200);
        assertEquals(1_200_000, summary.get("totalObservedForegroundMillis").asLong());
        assertEquals(3, summary.get("totalObservedLaunchCount").asLong());
        call("GET", "/api/v1/devices/" + id + "/info", second, null, 404);
        call("POST", "/api/v1/devices/me/sync", first, snapshot, 401);
        call("DELETE", "/api/v1/devices/" + id, first, null, 204);
        call("POST", "/api/v1/devices/me/sync", deviceToken, snapshot, 401);
        String next = text(call("POST", "/api/v1/pairing/codes", first, null, 201), "pairingCode");
        JsonNode repaired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", next, "agentId", agent, "deviceName", "Test TV"), 201);
        assertNotEquals(id, repaired.get("deviceId").asLong());
        JsonNode empty = call("GET", "/api/v1/devices/" + repaired.get("deviceId").asLong()
                + "/usage?from=2026-12-17&to=2026-12-17", first, null, 200);
        assertEquals(0, empty.get("items").size());
    }

    @Test
    void rejectsEmptyInvalidAndCrossRoleSyncRequests() throws Exception {
        String parent = token("invalid-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        String deviceToken = text(paired, "deviceToken");
        call("POST", "/api/v1/devices/me/sync", deviceToken, Map.of(), 400);
        call("POST", "/api/v1/devices/me/sync", deviceToken, Map.of("dailyUsage", java.util.List.of(
                Map.of("packageName", "bad package", "usageDate", "2026-12-17", "totalForegroundMillis", -1,
                        "launchCount", 0, "sourceUpdatedAt", Instant.now().toString()))), 400);
    }

    @Test
    void rejectsContentLengthAndChunkedOversizeBodiesBeforePersistence() throws Exception {
        String parent = token("body-limit-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        String deviceToken = text(paired, "deviceToken");
        byte[] oversized = new byte[512 * 1024 + 1];
        Arrays.fill(oversized, (byte) 'x');

        var fixed = raw("POST", "/api/v1/devices/me/sync", deviceToken,
                HttpRequest.BodyPublishers.ofByteArray(oversized));
        assertEquals(413, fixed.statusCode(), fixed.body());
        var chunked = raw("POST", "/api/v1/devices/me/sync", deviceToken,
                HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(oversized)));
        assertEquals(413, chunked.statusCode(), chunked.body());

        long deviceId = paired.get("deviceId").asLong();
        JsonNode usage = call("GET", "/api/v1/devices/" + deviceId
                + "/usage?from=2026-12-17&to=2026-12-17", parent, null, 200);
        assertEquals(0, usage.get("items").size());
    }

    @Test
    void ordersSnapshotsInventoryLifecycleAndLocalUsageDates() throws Exception {
        String parent = token("ordering-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        long deviceId = paired.get("deviceId").asLong();
        String deviceToken = text(paired, "deviceToken");
        sync(deviceToken, Map.of("deviceInfo", Map.of("capturedAt", "2026-12-17T08:00:00Z", "model", "TV"),
                        "applicationInventory", inventory("2026-12-17T08:00:00Z", app("com.example.a", "A", 1), app("com.example.b", "B", 1))),
                java.util.List.of(usage("com.example.a", "2026-12-16", 100, 1, "2026-12-16T08:00:00Z"),
                        usage("com.example.c", "2026-12-17", 50, 2, "2026-12-17T08:00:00Z")), "2026-12-17T08:00:00Z");

        sync(deviceToken, Map.of("deviceInfo", Map.of("capturedAt", "2026-12-16T08:00:00Z", "model", "stale")),
                java.util.List.of(), "2026-12-16T08:00:00Z");
        JsonNode info = call("GET", "/api/v1/devices/" + deviceId + "/info", parent, null, 200);
        assertEquals("TV", info.get("model").asString());

        sync(deviceToken, Map.of("deviceInfo", Map.of("capturedAt", "2026-12-17T08:00:00Z", "model", "equal")),
                java.util.List.of(), "2026-12-17T08:00:00Z");
        assertEquals("TV", call("GET", "/api/v1/devices/" + deviceId + "/info", parent, null, 200).get("model").asString());
        sync(deviceToken, Map.of("deviceInfo", Map.of("capturedAt", "2026-12-18T08:00:00Z", "model", "new")),
                java.util.List.of(), "2026-12-18T08:00:00Z");
        assertEquals("new", call("GET", "/api/v1/devices/" + deviceId + "/info", parent, null, 200).get("model").asString());

        sync(deviceToken, Map.of("applicationInventory", inventory("2026-12-18T08:00:00Z", app("com.example.a", "A2", 2))),
                java.util.List.of(), "2026-12-18T08:00:00Z");
        JsonNode withAbsent = call("GET", "/api/v1/devices/" + deviceId + "/applications?includeAbsent=true", parent, null, 200);
        assertEquals("A2", item(withAbsent, "com.example.a").get("appName").asString(), withAbsent.toString());
        assertFalse(item(withAbsent, "com.example.b").get("isPresent").asBoolean());
        sync(deviceToken, Map.of("applicationInventory", inventory("2026-12-19T08:00:00Z", app("com.example.b", "B2", 2))),
                java.util.List.of(), "2026-12-19T08:00:00Z");
        sync(deviceToken, Map.of("applicationInventory", inventory("2026-12-20T08:00:00Z")), java.util.List.of(), "2026-12-20T08:00:00Z");
        assertEquals(0, call("GET", "/api/v1/devices/" + deviceId + "/applications", parent, null, 200).get("items").size());
        sync(deviceToken, Map.of(), java.util.List.of(usage("com.example.c", "2026-12-18", 70, 3, "2026-12-18T08:00:00Z")), "2026-12-18T08:00:00Z");

        JsonNode page = call("GET", "/api/v1/devices/" + deviceId + "/usage?from=2026-12-16&to=2026-12-18&page=0&size=1", parent, null, 200);
        assertEquals(1, page.get("items").size());
        assertEquals("2026-12-16", page.get("items").get(0).get("usageDate").asString());
        call("GET", "/api/v1/devices/" + deviceId + "/usage?from=2026-12-01&to=2027-01-01", parent, null, 400);
        call("GET", "/api/v1/devices/" + deviceId + "/applications?page=100001", parent, null, 400);
        call("GET", "/api/v1/devices/" + deviceId + "/info", deviceToken, null, 401);
        call("DELETE", "/api/v1/devices/" + deviceId, parent, null, 204);
        call("GET", "/api/v1/devices/" + deviceId + "/usage?from=2026-12-17&to=2026-12-17", parent, null, 404);
    }

    @Test
    void rejectsDuplicateInventoryPackagesWithoutPersistence() throws Exception {
        String parent = token("duplicate-inventory-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        long deviceId = paired.get("deviceId").asLong();
        String deviceToken = text(paired, "deviceToken");
        var duplicate = Map.of("applicationInventory", inventory("2026-12-17T08:00:00Z",
                app("com.duplicate.tv", "First", 1), app("com.duplicate.tv", "Second", 2)));
        call("POST", "/api/v1/devices/me/sync", deviceToken, duplicate, 400);
        assertEquals(0, call("GET", "/api/v1/devices/" + deviceId + "/applications", parent, null, 200)
                .get("items").size());
    }

    @Test
    void concurrentSyncsAreSerializedAndNewerSnapshotWins() throws Exception {
        String parent = token("concurrent-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        long deviceId = paired.get("deviceId").asLong();
        String deviceToken = text(paired, "deviceToken");
        var barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var old = CompletableFuture.supplyAsync(() -> concurrentSync(deviceToken, barrier, "2026-12-17T08:00:00Z", 100), pool);
            var newer = CompletableFuture.supplyAsync(() -> concurrentSync(deviceToken, barrier, "2026-12-17T09:00:00Z", 200), pool);
            assertEquals(java.util.List.of(200, 200), java.util.List.of(old.get(15, TimeUnit.SECONDS), newer.get(15, TimeUnit.SECONDS)).stream().sorted().toList());
        } finally {
            pool.shutdownNow();
        }
        JsonNode usage = call("GET", "/api/v1/devices/" + deviceId + "/usage?from=2026-12-17&to=2026-12-17", parent, null, 200);
        assertEquals(1, usage.get("items").size());
        assertEquals(200, usage.get("items").get(0).get("totalForegroundMillis").asLong());
        assertEquals("new", call("GET", "/api/v1/devices/" + deviceId + "/info", parent, null, 200)
                .get("model").asString());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM daily_app_usage WHERE device_id = ?", Integer.class, deviceId));
    }

    @Test
    void syncAndUnpairRaceLeavesNoWritableDeviceToken() throws Exception {
        String parent = token("unpair-race-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        long deviceId = paired.get("deviceId").asLong();
        String deviceToken = text(paired, "deviceToken");
        var barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var sync = CompletableFuture.supplyAsync(() -> concurrentSync(deviceToken, barrier, "2026-12-17T08:00:00Z", 100), pool);
            var unpair = CompletableFuture.supplyAsync(() -> concurrentDelete(parent, deviceId, barrier), pool);
            int syncStatus = sync.get(15, TimeUnit.SECONDS);
            assertTrue(syncStatus == 200 || syncStatus == 401);
            assertEquals(204, unpair.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(401, raw("POST", "/api/v1/devices/me/sync", deviceToken,
                HttpRequest.BodyPublishers.ofString("{\"dailyUsage\":[]}")).statusCode());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE id = ? AND unpaired_at IS NOT NULL", Integer.class, deviceId));
    }

    @Test
    void persistenceFailureRollsBackAllSynchronizationSections() throws Exception {
        String parent = token("rollback-" + UUID.randomUUID() + "@example.test");
        String code = text(call("POST", "/api/v1/pairing/codes", parent, null, 201), "pairingCode");
        JsonNode paired = call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
        long deviceId = paired.get("deviceId").asLong();
        String deviceToken = text(paired, "deviceToken");
        var oversizedAbis = java.util.List.of("a".repeat(32), "b".repeat(32), "c".repeat(32), "d".repeat(32),
                "e".repeat(32), "f".repeat(32), "g".repeat(32), "h".repeat(32));
        var body = Map.of("deviceInfo", Map.of("capturedAt", "2026-12-17T08:00:00Z", "model", "must-rollback",
                        "supportedAbis", oversizedAbis),
                "applicationInventory", inventory("2026-12-17T08:00:00Z", app("com.rollback.tv", "Rollback", 1)),
                "dailyUsage", java.util.List.of(usage("com.rollback.tv", "2026-12-17", 10, 1, "2026-12-17T08:00:00Z")));
        var response = raw("POST", "/api/v1/devices/me/sync", deviceToken,
                HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        assertEquals(503, response.statusCode(), response.body());
        JsonNode info = call("GET", "/api/v1/devices/" + deviceId + "/info", parent, null, 200);
        assertTrue(info.get("model").isNull());
        assertTrue(info.get("lastSeenAt").isNull());
        assertEquals(0, call("GET", "/api/v1/devices/" + deviceId + "/applications", parent, null, 200).get("items").size());
        assertEquals(0, call("GET", "/api/v1/devices/" + deviceId + "/usage?from=2026-12-17&to=2026-12-17", parent, null, 200).get("items").size());
    }

    private void sync(String token, Map<String, Object> sections, java.util.List<Map<String, Object>> usage,
            String ignoredTimestamp) throws Exception {
        var body = new java.util.HashMap<String, Object>(sections);
        if (usage != null) body.put("dailyUsage", usage);
        call("POST", "/api/v1/devices/me/sync", token, body, 200);
    }

    private static Map<String, Object> inventory(String capturedAt, Map<String, Object>... apps) {
        return Map.of("capturedAt", capturedAt, "applications", Arrays.asList(apps));
    }

    private static Map<String, Object> app(String packageName, String name, long versionCode) {
        return Map.of("packageName", packageName, "appName", name, "versionName", "1.0",
                "versionCode", versionCode, "isSystemApp", false, "isUpdatedSystemApp", false,
                "isEnabled", true, "hasTvLauncher", true, "hasStandardLauncher", false);
    }

    private static Map<String, Object> usage(String packageName, String date, long duration, long launches,
            String sourceUpdatedAt) {
        return Map.of("packageName", packageName, "usageDate", date, "totalForegroundMillis", duration,
                "launchCount", launches, "sourceUpdatedAt", sourceUpdatedAt);
    }

    private int concurrentSync(String token, CyclicBarrier barrier, String sourceUpdatedAt, long duration) {
        try {
            barrier.await(15, TimeUnit.SECONDS);
            return raw("POST", "/api/v1/devices/me/sync", token, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                    Map.of("deviceInfo", Map.of("capturedAt", sourceUpdatedAt,
                                    "model", duration == 200 ? "new" : "old"),
                            "dailyUsage", java.util.List.of(usage("com.concurrent.tv", "2026-12-17", duration, 1, sourceUpdatedAt)))))).statusCode();
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private int concurrentDelete(String token, long deviceId, CyclicBarrier barrier) {
        try {
            barrier.await(15, TimeUnit.SECONDS);
            return raw("DELETE", "/api/v1/devices/" + deviceId, token, HttpRequest.BodyPublishers.noBody()).statusCode();
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }

    private String token(String email) throws Exception {
        call("POST", "/api/v1/auth/register", null,
                Map.of("email", email, "password", PASSWORD, "displayName", "Parent"), 201);
        return text(call("POST", "/api/v1/auth/login", null,
                Map.of("email", email, "password", PASSWORD), 200), "accessToken");
    }

    private JsonNode call(String method, String path, String token, Object body, int expected) throws Exception {
        HttpResponse<String> response;
        if (body == null) response = raw(method, path, token, HttpRequest.BodyPublishers.noBody());
        else response = raw(method, path, token, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        assertEquals(expected, response.statusCode(), response.body());
        return response.body().isBlank() ? JSON.createObjectNode() : JSON.readTree(response.body());
    }

    private HttpResponse<String> raw(String method, String path, String token,
            HttpRequest.BodyPublisher body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (method.equals("POST")) request.header("Content-Type", "application/json");
        return http.send(request.method(method, body).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String text(JsonNode node, String field) { return node.get(field).asString(); }

    private static JsonNode item(JsonNode page, String packageName) {
        for (JsonNode item : page.get("items")) {
            if (packageName.equals(item.get("packageName").asString())) return item;
        }
        fail("Missing application " + packageName);
        return null;
    }
    private static String secret() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
