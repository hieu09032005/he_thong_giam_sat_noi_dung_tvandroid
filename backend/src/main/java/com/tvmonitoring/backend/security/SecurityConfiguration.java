package com.tvmonitoring.backend.security;

import com.tvmonitoring.backend.repository.DeviceTokenRepository;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfiguration {
    private static final long MAX_REQUEST_BYTES = 512 * 1024;
    private static final PathPatternRequestMatcher.Builder PATH = PathPatternRequestMatcher.withDefaults();
    private static final RequestMatcher REGISTER = PATH.matcher(HttpMethod.POST, "/api/v1/auth/register");
    private static final RequestMatcher LOGIN = PATH.matcher(HttpMethod.POST, "/api/v1/auth/login");
    private static final RequestMatcher PAIR = PATH.matcher(HttpMethod.POST, "/api/v1/devices/pair");
    private static final RequestMatcher CODE = PATH.matcher(HttpMethod.POST, "/api/v1/pairing/codes");
    private static final RequestMatcher DEVICE = PATH.matcher(HttpMethod.GET, "/api/v1/devices/me");
    private static final RequestMatcher DEVICE_SYNC = PATH.matcher(HttpMethod.POST, "/api/v1/devices/me/sync");
    private static final RequestMatcher PARENT = new OrRequestMatcher(CODE,
            PATH.matcher(HttpMethod.GET, "/api/v1/auth/me"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}"),
            PATH.matcher(HttpMethod.DELETE, "/api/v1/devices/{id:[0-9]+}"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/info"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/applications"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/usage"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/usage/summary"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/policies"),
            PATH.matcher(HttpMethod.POST, "/api/v1/devices/{id:[0-9]+}/policies"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/policies/{policyId:[0-9]+}"),
            PATH.matcher(HttpMethod.PUT, "/api/v1/devices/{id:[0-9]+}/policies/{policyId:[0-9]+}"),
            PATH.matcher(HttpMethod.DELETE, "/api/v1/devices/{id:[0-9]+}/policies/{policyId:[0-9]+}"),
            PATH.matcher(HttpMethod.GET, "/api/v1/devices/{id:[0-9]+}/violations"));

    public record DevicePrincipal(long id, long tokenId) {}

    @Bean Clock clock() { return Clock.systemUTC(); }

    @Bean SecuritySecrets securitySecrets(SecurityProperties properties) {
        return new SecuritySecrets(properties.jwtSecret(), properties.pairingSecret());
    }

    @Bean BCryptPasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean
    SecurityFilterChain api(HttpSecurity http, ParentJwt jwt, DeviceCredentials credentials,
            DeviceTokenRepository tokens, RequestLimits limits) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(Customizer.withDefaults())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, cause) -> unauthorized(response))
                        .accessDeniedHandler((request, response, cause) ->
                                error(response, 403, "forbidden", "Access denied.")))
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(PATH.matcher(HttpMethod.GET, "/api/v1/health"), REGISTER, LOGIN, PAIR).permitAll()
                        .requestMatchers(DEVICE, DEVICE_SYNC).hasRole("DEVICE")
                        .requestMatchers(PARENT).hasRole("PARENT")
                        .anyRequest().denyAll())
                .addFilterBefore(new ApiFilter(jwt, credentials, tokens, limits), AnonymousAuthenticationFilter.class)
                .build();
    }

    private record Limit(String name, int perSubject, int global) {}

    private static final class ApiFilter extends OncePerRequestFilter {
        private final ParentJwt jwt;
        private final DeviceCredentials credentials;
        private final DeviceTokenRepository tokens;
        private final RequestLimits limits;

        private ApiFilter(ParentJwt jwt, DeviceCredentials credentials, DeviceTokenRepository tokens, RequestLimits limits) {
            this.jwt = jwt;
            this.credentials = credentials;
            this.tokens = tokens;
            this.limits = limits;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            if (request.getContentLengthLong() > MAX_REQUEST_BYTES) {
                error(response, 413, "request_too_large", "Request body is too large.");
                return;
            }
            String subject = request.getRemoteAddr();
            Limit limit = publicLimit(request);
            try {
                if (DEVICE.matches(request) || DEVICE_SYNC.matches(request) || PARENT.matches(request)) {
                    String token = bearer(request);
                    if (DEVICE.matches(request) || DEVICE_SYNC.matches(request)) {
                        if (token == null || !DeviceCredentials.isDeviceToken(token)) {
                            unauthorized(response);
                            return;
                        }
                        String hash = credentials.tokenHash(token);
                        var stored = tokens.findByTokenHashAndRevokedAtIsNull(hash);
                        if (stored.isEmpty()) {
                            unauthorized(response);
                            return;
                        }
                        authenticate(new DevicePrincipal(stored.get().deviceId(), stored.get().id()), "ROLE_DEVICE");
                    } else {
                        if (token == null || DeviceCredentials.isDeviceToken(token)) {
                            unauthorized(response);
                            return;
                        }
                        long id = jwt.authenticate(token);
                        authenticate(id, "ROLE_PARENT");
                        if (CODE.matches(request)) {
                            limit = new Limit("pairing-code", 6, 120);
                            subject = Long.toString(id);
                        }
                    }
                }
            } catch (JwtException | IllegalArgumentException invalid) {
                unauthorized(response);
                return;
            } catch (DataAccessException unavailable) {
                error(response, 503, "service_unavailable", "Service temporarily unavailable.");
                return;
            }
            if (limit != null && !limits.allow(limit.name(), subject, limit.perSubject(), limit.global())) {
                response.setHeader("Retry-After", "60");
                error(response, 429, "rate_limited", "Too many requests. Try again later.");
                return;
            }
            try {
                chain.doFilter(LimitedBodyRequest.capture(request, MAX_REQUEST_BYTES), response);
            } catch (RequestBodyTooLargeException tooLarge) {
                if (response.isCommitted()) throw tooLarge;
                error(response, 413, "request_too_large", "Request body is too large.");
            }
        }

        private static Limit publicLimit(HttpServletRequest request) {
            if (REGISTER.matches(request)) return new Limit("register", 8, 120);
            if (LOGIN.matches(request)) return new Limit("login", 12, 120);
            if (PAIR.matches(request)) return new Limit("redeem", 12, 120);
            return null;
        }

        private static String bearer(HttpServletRequest request) {
            var values = request.getHeaders("Authorization");
            if (!values.hasMoreElements()) return null;
            String header = values.nextElement();
            if (values.hasMoreElements() || header.length() > 2048 || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
                return null;
            }
            String value = header.substring(7);
            return value.isEmpty() || value.chars().anyMatch(Character::isWhitespace) ? null : value;
        }

        private static void authenticate(Object principal, String role) {
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    principal, null, List.of(new SimpleGrantedAuthority(role))));
            SecurityContextHolder.setContext(context);
        }
    }

    private static final class LimitedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        private ServletInputStream input;
        private BufferedReader reader;

        private LimitedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        private static LimitedBodyRequest capture(HttpServletRequest request, long limit) throws IOException {
            try (var input = request.getInputStream()) {
                long declared = request.getContentLengthLong();
                int initial = declared > 0 && declared <= limit ? (int) declared : 0;
                var body = new ByteArrayOutputStream(initial);
                byte[] buffer = new byte[8192];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > limit) throw new RequestBodyTooLargeException();
                    body.write(buffer, 0, read);
                }
                return new LimitedBodyRequest(request, body.toByteArray());
            }
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (input == null) input = new CachedBodyInputStream(body);
            return input;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                Charset charset = getCharacterEncoding() == null
                        ? StandardCharsets.UTF_8 : Charset.forName(getCharacterEncoding());
                reader = new BufferedReader(new InputStreamReader(getInputStream(), charset));
            }
            return reader;
        }
    }

    private static final class CachedBodyInputStream extends ServletInputStream {
        private final ByteArrayInputStream delegate;

        private CachedBodyInputStream(byte[] body) { delegate = new ByteArrayInputStream(body); }

        @Override
        public int read() throws IOException {
            return delegate.read();
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            return delegate.read(bytes, offset, length);
        }

        @Override
        public long skip(long length) throws IOException {
            return delegate.skip(length);
        }

        @Override
        public int available() { return delegate.available(); }

        @Override
        public void close() { }

        @Override
        public boolean isFinished() { return delegate.available() == 0; }

        @Override
        public boolean isReady() { return true; }

        @Override
        public void setReadListener(ReadListener listener) {
            if (listener == null) return;
            try { listener.onAllDataRead(); }
            catch (IOException failure) { listener.onError(failure); }
        }
    }

    private static void unauthorized(HttpServletResponse response) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        error(response, 401, "unauthorized", "Authentication required or invalid.");
    }

    private static void error(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
