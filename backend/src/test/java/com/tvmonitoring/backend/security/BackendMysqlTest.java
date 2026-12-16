package com.tvmonitoring.backend.security;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "BE02_TEST_DB_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:(?!3306/)[0-9]{1,5}/tvmonitoring_be02_test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BackendMysqlTest {
    private static final String PASSWORD = "FixturePassword123!";
    private static final String AUTH = "/api/v1/auth";
    private static final String DEVICES = "/api/v1/devices";
    private static final String CODES = "/api/v1/pairing/codes";
    private static final AtomicReference<Instant> NOW = new AtomicReference<>(Instant.now());
    private static final AtomicLong RATE_TIME = new AtomicLong();
    private static final ConcurrentLinkedQueue<String> NEXT_CODES = new ConcurrentLinkedQueue<>();
    private static final AtomicReference<String> REUSED_TOKEN = new AtomicReference<>();

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeviceCredentials credentials;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = JsonMapper.builder().build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("BE02_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("BE02_TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("BE02_TEST_DB_PASSWORD"));
        String jwt = ParentJwtTest.secret();
        String pairing = ParentJwtTest.secret();
        registry.add("tvmonitoring.security.jwt-secret", () -> jwt);
        registry.add("tvmonitoring.security.pairing-secret", () -> pairing);
    }

    @TestConfiguration
    static class Fixtures {
        @Bean @Primary Clock fixtureClock() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
                @Override public Instant instant() { return NOW.get(); }
            };
        }

        @Bean @Primary RequestLimits fixtureLimits() {
            return new RequestLimits(RATE_TIME::get);
        }

        @Bean @Primary DeviceCredentials fixtureCredentials(SecuritySecrets secrets) {
            return new DeviceCredentials(secrets) {
                @Override public String newPairingCode() {
                    String next = NEXT_CODES.poll();
                    return next == null ? super.newPairingCode() : next;
                }

                @Override public String newDeviceToken() {
                    String token = REUSED_TOKEN.getAndSet(null);
                    return token == null ? super.newDeviceToken() : token;
                }
            };
        }
    }

    @BeforeEach void resetFixtures() {
        RATE_TIME.addAndGet(Duration.ofMinutes(2).toNanos());
        NOW.set(Instant.now());
        NEXT_CODES.clear();
        REUSED_TOKEN.set(null);
    }

    @Test void healthIsPublicAndFlywayAppliedTheMigration() throws Exception {
        assertEquals(json.readTree("{\"status\":\"UP\"}"), call("GET", "/api/v1/health", null, null, 200));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1", Integer.class));
        assertEquals("utf8mb4", jdbc.queryForObject("SELECT @@character_set_database", String.class));
    }

    @Test void registerNormalizesEmailAndStoresOnlyBcrypt() throws Exception {
        String email = email();
        JsonNode parent = register(email.toUpperCase(java.util.Locale.ROOT), PASSWORD, " Parent ", 201);
        assertEquals(email, field(parent, "email"));
        assertEquals("Parent", field(parent, "displayName"));
        assertEquals(5, parent.size());
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
        assertNotEquals(PASSWORD, hash);
        assertTrue(hash.startsWith("$2a$12$"));
        register(email, PASSWORD, "Another parent", 409);
    }

    @Test void rejectsInvalidEmailPasswordAndDisplayName() throws Exception {
        register("not-an-email", PASSWORD, "Parent", 400);
        register(email(), "short", "Parent", 400);
        register(email(), "á".repeat(37), "Parent", 400);
        register(email(), PASSWORD, "   ", 400);
    }

    @Test void loginProfileAndGenericCredentialFailures() throws Exception {
        String email = email();
        JsonNode created = register(email, PASSWORD, "Parent", 201);
        JsonNode login = call("POST", AUTH + "/login", null, Map.of("email", email, "password", PASSWORD), 200);
        assertEquals("Bearer", field(login, "tokenType"));
        assertEquals(86_400, login.get("expiresIn").asLong());
        assertEquals(created, call("GET", AUTH + "/me", field(login, "accessToken"), null, 200));
        JsonNode wrong = call("POST", AUTH + "/login", null, Map.of("email", email, "password", "incorrect"), 401);
        assertEquals(wrong, call("POST", AUTH + "/login", null, Map.of("email", email(), "password", "incorrect"), 401));
        call("GET", AUTH + "/me", null, null, 401);
        call("GET", AUTH + "/me", "invalid", null, 401);
    }

    @Test void generatesSixDigitsRevokesPreviousAndRejectsExpiredCode() throws Exception {
        String parent = createParent();
        NEXT_CODES.add("000042");
        JsonNode created = call("POST", CODES, parent, null, 201);
        assertEquals("000042", field(created, "pairingCode"));
        assertEquals(NOW.get().plusSeconds(300).truncatedTo(java.time.temporal.ChronoUnit.MICROS),
                Instant.parse(field(created, "expiresAt")));
        String hash = jdbc.queryForObject("SELECT code_hash FROM device_pairing_codes WHERE active_code_hash = ?",
                String.class, credentials.codeHash("000042"));
        assertNotEquals("000042", hash);
        NEXT_CODES.add("000042");
        NEXT_CODES.add("000043");
        assertEquals("000043", code(parent));
        pair("000042", UUID.randomUUID(), 400);
        NOW.updateAndGet(t -> t.plusSeconds(300));
        pair("000043", UUID.randomUUID(), 400);
    }

    @Test void retriesGlobalCodeCollisionWithoutRevokingOtherParentsCode() throws Exception {
        String first = createParent();
        String second = createParent();
        NEXT_CODES.addAll(List.of("000110", "000110", "000111"));
        assertEquals("000110", code(first));
        assertEquals("000111", code(second));
        pair("000110", UUID.randomUUID(), 201);
        pair("000111", UUID.randomUUID(), 201);
    }

    @Test void pairingValidatesInputRejectsReuseAndPreservesCodeAfterDuplicateAgent() throws Exception {
        String parent = createParent();
        String first = code(parent);
        UUID agent = UUID.randomUUID();
        call("POST", DEVICES + "/pair", null, pairing(first, "not-a-uuid"), 400);
        assertEquals(agent.toString(), field(pair(first, agent, 201), "agentId"));
        pair(first, UUID.randomUUID(), 400);
        String next = code(parent);
        pair(next, agent, 409);
        pair(next, UUID.randomUUID(), 201);
    }

    @Test void failureAfterDeviceInsertRollsBackDeviceAndCodeConsumption() throws Exception {
        String parent = createParent();
        JsonNode first = pair(code(parent), UUID.randomUUID(), 201);
        String candidate = code(parent);
        UUID agent = UUID.randomUUID();
        REUSED_TOKEN.set(field(first, "deviceToken"));
        pair(candidate, agent, 503);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE agent_id = ?", Integer.class, agent.toString()));
        pair(candidate, agent, 201);
    }

    @Test void concurrentRedemptionUsesCodeOnce() throws Exception {
        String code = code(createParent());
        var a = http.sendAsync(request("POST", DEVICES + "/pair", null, pairing(code, UUID.randomUUID().toString())),
                HttpResponse.BodyHandlers.ofString());
        var b = http.sendAsync(request("POST", DEVICES + "/pair", null, pairing(code, UUID.randomUUID().toString())),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(List.of(201, 400), List.of(a.get(15, TimeUnit.SECONDS).statusCode(),
                b.get(15, TimeUnit.SECONDS).statusCode()).stream().sorted().toList());
    }

    @Test void concurrentPairingOfSameAgentNeverTransfersOwnership() throws Exception {
        String first = code(createParent());
        String second = code(createParent());
        String agent = UUID.randomUUID().toString();
        var a = http.sendAsync(request("POST", DEVICES + "/pair", null, pairing(first, agent)), HttpResponse.BodyHandlers.ofString());
        var b = http.sendAsync(request("POST", DEVICES + "/pair", null, pairing(second, agent)), HttpResponse.BodyHandlers.ofString());
        assertEquals(List.of(201, 409), List.of(a.get(15, TimeUnit.SECONDS).statusCode(),
                b.get(15, TimeUnit.SECONDS).statusCode()).stream().sorted().toList());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE agent_id = ?", Integer.class, agent));
    }

    @Test void authenticatesDeviceAndKeepsParentAndDeviceRolesSeparate() throws Exception {
        String parent = createParent();
        JsonNode pair = pair(code(parent), UUID.randomUUID(), 201);
        String token = field(pair, "deviceToken");
        assertEquals("Bearer", field(pair, "tokenType"));
        String hash = jdbc.queryForObject("SELECT token_hash FROM device_tokens WHERE device_id = ?",
                String.class, pair.get("deviceId").asLong());
        assertEquals(credentials.tokenHash(token), hash);
        assertNotEquals(token, hash);
        JsonNode me = call("GET", DEVICES + "/me", token, null, 200);
        assertEquals(pair.get("deviceId").asLong(), me.get("id").asLong());
        assertFalse(me.get("lastSeenAt").isNull());
        assertEquals(7, me.size());
        call("GET", DEVICES + "/me", credentials.newDeviceToken(), null, 401);
        call("GET", DEVICES + "/me", parent, null, 401);
        call("GET", AUTH + "/me", token, null, 401);
        call("GET", DEVICES, token, null, 401);
        call("GET", "/api/v1/unspecified", parent, null, 401, 403);
    }

    @Test void limitsAccessToOwnersRevokesAllTokensAndAllowsRepairing() throws Exception {
        String owner = createParent();
        String other = createParent();
        UUID agent = UUID.randomUUID();
        JsonNode first = pair(code(owner), agent, 201);
        long id = first.get("deviceId").asLong();
        String path = DEVICES + "/" + id;
        String token = field(first, "deviceToken");
        assertEquals(1, call("GET", DEVICES, owner, null, 200).size());
        assertEquals(0, call("GET", DEVICES, other, null, 200).size());
        assertEquals(id, call("GET", path, owner, null, 200).get("id").asLong());
        JsonNode hidden = call("GET", path, other, null, 404);
        assertEquals(hidden, call("GET", DEVICES + "/999999999", other, null, 404));
        call("DELETE", path, other, null, 404);
        call("GET", DEVICES + "/me", token, null, 200);
        String extra = credentials.newDeviceToken();
        jdbc.update("INSERT INTO device_tokens (device_id, token_hash, created_at) VALUES (?, ?, UTC_TIMESTAMP(6))",
                id, credentials.tokenHash(extra));
        assertEquals(0, call("DELETE", path, owner, null, 204).size());
        call("GET", DEVICES + "/me", token, null, 401);
        call("GET", DEVICES + "/me", extra, null, 401);
        call("GET", path, owner, null, 404);
        assertEquals(0, call("GET", DEVICES, owner, null, 200).size());
        JsonNode pairedAgain = pair(code(other), agent, 201);
        assertNotEquals(id, pairedAgain.get("deviceId").asLong());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE id = ? AND unpaired_at IS NOT NULL",
                Integer.class, id));
    }

    @Test void rateLimitsRegistrationAndIgnoresForwardedIp() throws Exception {
        for (int i = 0; i < 8; i++) register(email(), "short", "Parent", 400);
        var request = HttpRequest.newBuilder(uri(AUTH + "/register")).header("X-Forwarded-For", "203.0.113.8")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(429, response.statusCode());
        assertEquals("60", response.headers().firstValue("Retry-After").orElseThrow());
    }

    @Test void rateLimitsLoginPairingGenerationAndRedemption() throws Exception {
        String parent = createParent();
        for (int i = 0; i < 11; i++) {
            call("POST", AUTH + "/login", null, Map.of("email", email(), "password", "incorrect"), 401);
        }
        call("POST", AUTH + "/login", null, Map.of("email", email(), "password", "incorrect"), 429);
        for (int i = 0; i < 6; i++) code(parent);
        call("POST", CODES, parent, null, 429);
        for (int i = 0; i < 12; i++) {
            call("POST", DEVICES + "/pair", null, pairing("invalid", UUID.randomUUID().toString()), 400);
        }
        call("POST", DEVICES + "/pair", null, pairing("invalid", UUID.randomUUID().toString()), 429);
    }

    private String createParent() throws Exception {
        String email = email();
        register(email, PASSWORD, "Parent", 201);
        return field(call("POST", AUTH + "/login", null, Map.of("email", email, "password", PASSWORD), 200), "accessToken");
    }

    private JsonNode register(String email, String password, String name, int status) throws Exception {
        return call("POST", AUTH + "/register", null, Map.of("email", email, "password", password, "displayName", name), status);
    }

    private String code(String parent) throws Exception {
        return field(call("POST", CODES, parent, null, 201), "pairingCode");
    }

    private JsonNode pair(String code, UUID agent, int status) throws Exception {
        return call("POST", DEVICES + "/pair", null, pairing(code, agent.toString()), status);
    }

    private static Map<String, String> pairing(String code, String agent) {
        return Map.of("pairingCode", code, "agentId", agent, "deviceName", "Living Room TV");
    }

    private JsonNode call(String method, String path, String token, Object body, int... expected) throws Exception {
        var response = http.send(request(method, path, token, body), HttpResponse.BodyHandlers.ofString());
        assertTrue(java.util.Arrays.stream(expected).anyMatch(code -> code == response.statusCode()),
                () -> method + " " + path + " returned HTTP " + response.statusCode()
                        + " with " + (response.statusCode() >= 400 ? response.body() : "a successful response"));
        return response.body().isEmpty() ? json.createObjectNode() : json.readTree(response.body());
    }

    private HttpRequest request(String method, String path, String token, Object body) {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(15));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body == null) return request.method(method, HttpRequest.BodyPublishers.noBody()).build();
        return request.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
    }

    private URI uri(String path) { return URI.create("http://127.0.0.1:" + port + path); }

    private static String field(JsonNode response, String name) {
        return response.get(name).asString();
    }

    private static String email() { return UUID.randomUUID() + "@example.test"; }
}
