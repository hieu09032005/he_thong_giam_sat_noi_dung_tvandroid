package com.tvmonitoring.backend.security;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** BE04 integration coverage against an isolated MySQL fixture, never the official database. */
@EnabledIfEnvironmentVariable(named = "BE04_TEST_DB_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:(?!3306/)[0-9]{1,5}/tvmonitoring_be04_test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PolicyMysqlTest {
    private static final String PASSWORD = "FixturePassword123!";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("BE04_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("BE04_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("BE04_TEST_DB_PASSWORD"));
        registry.add("tvmonitoring.security.jwt-secret", PolicyMysqlTest::secret);
        registry.add("tvmonitoring.security.pairing-secret", PolicyMysqlTest::secret);
    }

    @Test
    void deviceWritesAreScopedReplaySafeAndVersioned() throws Exception {
        String parent = token();
        var device = pair(parent);
        String agent = device.get("deviceToken").asString();
        String pkg = "com.example.kids";
        sync(agent, Map.of("applicationInventory", inventory(pkg)));
        String path = "/api/v1/devices/" + device.get("deviceId").asLong() + "/policies";
        String endpoint = "/api/v1/devices/me/sync";
        var create = Map.of("policyMutation", Map.of("operation","CREATE","mutationId",UUID.randomUUID(),
                "packageName",pkg,"expectedVersion",0,"baseRevision",0,"policyType","ALWAYS_RESTRICTED","enabled",true));
        sync(agent, create);
        sync(agent, create);
        var rule = call("GET", path, parent, null, 200).get("items").get(0);
        assertEquals(1, rule.get("version").asLong());
        var edit = Map.of("policyMutation", Map.of("operation","UPDATE","mutationId",UUID.randomUUID(),
                "packageName",pkg,"expectedVersion",1,"baseRevision",1,"policyType","DAILY_TIME_LIMIT",
                "dailyLimitMinutes",30,"enabled",false));
        sync(agent, edit);
        call("DELETE", path + "/" + rule.get("id").asLong() + "?expectedVersion=1", parent, null, 409);
        var other = pair(token()).get("deviceToken").asString();
        call("POST", endpoint, other, edit, 409);
        var remove = Map.of("policyMutation", Map.of("operation","DELETE","mutationId",UUID.randomUUID(),
                "packageName",pkg,"expectedVersion",2,"baseRevision",2));
        sync(agent, remove);
        sync(agent, create);
        assertEquals(0, call("GET", path, parent, null, 200).get("items").size());
        call("POST", path, parent, Map.of("packageName",pkg,"policyType","ALWAYS_RESTRICTED","enabled",true),201);
        sync(agent, remove);
        assertEquals(4, call("GET", path, parent, null, 200).get("items").get(0).get("version").asLong());
        call("POST", endpoint, agent, Map.of("policyMutation", Map.of("operation","DELETE",
                "mutationId",UUID.randomUUID(),"packageName",pkg,"expectedVersion",2,"baseRevision",2)),409);
    }

    @Test
    void crudRequiresObservedApplicationAndUsesOptimisticVersion() throws Exception {
        String parent = token();
        JsonNode paired = pair(parent);
        long id = paired.get("deviceId").asLong();
        String agent = paired.get("deviceToken").asString();
        sync(agent, Map.of("applicationInventory", inventory("com.example.kids")));

        JsonNode created = call("POST", "/api/v1/devices/" + id + "/policies", parent,
                Map.of("packageName", "com.example.kids", "policyType", "DAILY_TIME_LIMIT",
                        "dailyLimitMinutes", 30, "enabled", true), 201);
        assertEquals(1, created.get("version").asLong());
        long policyId = created.get("id").asLong();
        long revision = created.get("policyRevision").asLong();
        assertTrue(revision > 0);
        call("PUT", "/api/v1/devices/" + id + "/policies/" + policyId, parent,
                Map.of("policyType", "DAILY_TIME_LIMIT", "dailyLimitMinutes", 20, "enabled", true,
                        "expectedVersion", 1), 200);
        var stale = new java.util.HashMap<String, Object>();
        stale.put("policyType", "ALWAYS_RESTRICTED");
        stale.put("dailyLimitMinutes", null);
        stale.put("enabled", true);
        stale.put("expectedVersion", 1);
        call("PUT", "/api/v1/devices/" + id + "/policies/" + policyId, parent, stale, 409);
        call("DELETE", "/api/v1/devices/" + id + "/policies/" + policyId, parent, null, 204);
        JsonNode page = call("GET", "/api/v1/devices/" + id + "/policies", parent, null, 200);
        assertEquals(0, page.get("items").size());
        JsonNode recreated = call("POST", "/api/v1/devices/" + id + "/policies", parent,
                Map.of("packageName", "com.example.kids", "policyType", "ALWAYS_RESTRICTED", "enabled", true), 201);
        assertEquals(policyId, recreated.get("id").asLong());
        assertEquals(4, recreated.get("version").asLong());
        call("POST", "/api/v1/devices/" + id + "/policies", parent,
                Map.of("packageName", "com.missing.app", "policyType", "ALWAYS_RESTRICTED", "enabled", true), 400);
        call("POST", "/api/v1/devices/" + id + "/policies", parent,
                Map.of("packageName", "android", "policyType", "ALWAYS_RESTRICTED", "enabled", true), 400);
    }

    @Test
    void syncReturnsRevisionAndViolationIngestionIsIdempotent() throws Exception {
        String parent = token();
        JsonNode paired = pair(parent);
        long id = paired.get("deviceId").asLong();
        String agent = paired.get("deviceToken").asString();
        sync(agent, Map.of("applicationInventory", inventory("com.example.video")));
        JsonNode policy = call("POST", "/api/v1/devices/" + id + "/policies", parent,
                Map.of("packageName", "com.example.video", "policyType", "DAILY_TIME_LIMIT",
                        "dailyLimitMinutes", 10, "enabled", true), 201);
        long revision = policy.get("policyRevision").asLong();
        Map<String, Object> violation = Map.of("deduplicationKey", "evt-1", "packageName", "com.example.video",
                "policyRevision", policy.get("version").asLong(), "violationType", "LIMIT_REACHED",
                "usageDate", "2026-12-17", "usedMillis", 600000, "limitMillis", 600000,
                "detectedAt", 1797494400000L);
        JsonNode unchanged = call("POST", "/api/v1/devices/me/sync", agent,
                Map.of("knownPolicyRevision", revision, "policyViolations", java.util.List.of(violation)), 200);
        assertFalse(unchanged.get("policiesChanged").asBoolean());
        call("POST", "/api/v1/devices/me/sync", agent,
                Map.of("knownPolicyRevision", revision, "policyViolations", java.util.List.of(violation)), 200);
        JsonNode violations = call("GET", "/api/v1/devices/" + id
                + "/violations?from=2026-12-17&to=2026-12-17", parent, null, 200);
        assertEquals(1, violations.get("items").size());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM policy_violations WHERE device_id = ?", Integer.class, id));
    }

    @Test
    void concurrentSameViolationDoesNotDuplicate() throws Exception {
        String parent = token();
        JsonNode paired = pair(parent);
        long id = paired.get("deviceId").asLong();
        String agent = paired.get("deviceToken").asString();
        sync(agent, Map.of("applicationInventory", inventory("com.example.concurrent")));
        JsonNode policy = call("POST", "/api/v1/devices/" + id + "/policies", parent,
                Map.of("packageName", "com.example.concurrent", "policyType", "ALWAYS_RESTRICTED", "enabled", true), 201);
        Map<String, Object> violation = Map.of("deduplicationKey", "evt-concurrent", "packageName", "com.example.concurrent",
                "policyRevision", policy.get("version").asLong(), "violationType", "RESTRICTED",
                "usageDate", "2026-12-17", "usedMillis", 1, "detectedAt", 1797494400000L);
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> concurrentSync(agent, barrier, violation));
            var b = pool.submit(() -> concurrentSync(agent, barrier, violation));
            assertEquals(200, a.get(20, TimeUnit.SECONDS));
            assertEquals(200, b.get(20, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM policy_violations WHERE device_id = ? AND event_id = ?",
                Integer.class, id, "evt-concurrent"));
    }

    @Test
    void parentOnlyApisRejectDeviceTokenAndUnpairedDevice() throws Exception {
        String parent = token();
        JsonNode paired = pair(parent);
        long id = paired.get("deviceId").asLong();
        String agent = paired.get("deviceToken").asString();
        call("GET", "/api/v1/devices/" + id + "/policies", agent, null, 401);
        call("DELETE", "/api/v1/devices/" + id, parent, null, 204);
        call("GET", "/api/v1/devices/" + id + "/policies", parent, null, 404);
        call("POST", "/api/v1/devices/me/sync", agent, Map.of("knownPolicyRevision", 0), 401);
    }

    private int concurrentSync(String token, CyclicBarrier barrier, Map<String, Object> violation) {
        try {
            barrier.await(15, TimeUnit.SECONDS);
            return raw("POST", "/api/v1/devices/me/sync", token,
                    HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of(
                            "knownPolicyRevision", 1, "policyViolations", java.util.List.of(violation))))).statusCode();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private JsonNode pair(String parent) throws Exception {
        String code = call("POST", "/api/v1/pairing/codes", parent, null, 201).get("pairingCode").asString();
        return call("POST", "/api/v1/devices/pair", null,
                Map.of("pairingCode", code, "agentId", UUID.randomUUID().toString(), "deviceName", "TV"), 201);
    }

    private void sync(String token, Map<String, ?> body) throws Exception {
        call("POST", "/api/v1/devices/me/sync", token, body, 200);
    }

    private static Map<String, Object> inventory(String packageName) {
        return Map.of("capturedAt", "2026-12-17T08:00:00Z", "applications", java.util.List.of(
                Map.of("packageName", packageName, "appName", "Test", "versionCode", 1,
                        "isSystemApp", false, "isEnabled", true)));
    }

    private String token() throws Exception {
        String email = "be04-" + UUID.randomUUID() + "@example.test";
        call("POST", "/api/v1/auth/register", null,
                Map.of("email", email, "password", PASSWORD, "displayName", "Parent"), 201);
        return call("POST", "/api/v1/auth/login", null,
                Map.of("email", email, "password", PASSWORD), 200).get("accessToken").asString();
    }

    private JsonNode call(String method, String path, String token, Object body, int expected) throws Exception {
        HttpResponse<String> response = body == null
                ? raw(method, path, token, HttpRequest.BodyPublishers.noBody())
                : raw(method, path, token, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        assertEquals(expected, response.statusCode(), response.body());
        return response.body().isBlank() ? JSON.createObjectNode() : JSON.readTree(response.body());
    }

    private HttpResponse<String> raw(String method, String path, String token, HttpRequest.BodyPublisher body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (method.equals("POST") || method.equals("PUT")) request.header("Content-Type", "application/json");
        return http.send(request.method(method, body).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String secret() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
