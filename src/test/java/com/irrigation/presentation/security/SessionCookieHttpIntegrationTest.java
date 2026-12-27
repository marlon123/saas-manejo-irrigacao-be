package com.irrigation.presentation.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cookie e ciclo da sessão num servidor real (o {@code MockMvc} não emite o cookie do contêiner): nome,
 * HttpOnly, Secure, SameSite, renovação do identificador no login, expiração no logout e timeout de 30
 * minutos (Req 1.3, 1.4, 5.1). Os cookies são tratados à mão para os atributos ficarem visíveis.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.servlet.session.cookie.secure=true")
class SessionCookieHttpIntegrationTest extends SecurityIntegrationTest {

    @LocalServerPort
    int port;
    @Autowired
    ServerProperties serverProperties;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String path, String cookie, String csrf, String body)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20));
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        if (csrf != null) {
            request.header("X-CSRF-TOKEN", csrf);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String setCookie(HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("AGROFLUXO_SESSION=")).findFirst().orElse(null);
    }

    private static String cookiePair(String setCookie) {
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    @Test
    void sessionCookieHasTheExpectedNameAndAttributes() throws Exception {
        HttpResponse<String> response = send("GET", "/api/v1/auth/csrf", null, null, null);

        String cookie = setCookie(response);
        assertThat(cookie).isNotNull().startsWith("AGROFLUXO_SESSION=")
                .contains("HttpOnly").contains("Secure").contains("SameSite=Lax").contains("Path=/");
        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("JSESSIONID"));
        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("XSRF-TOKEN"));
    }

    @Test
    void sessionTimeoutIsThirtyMinutes() {
        assertThat(serverProperties.getServlet().getSession().getTimeout()).isEqualTo(Duration.ofMinutes(30));
        assertThat(serverProperties.getServlet().getSession().getCookie().getMaxAge()).isNull();
    }

    @Test
    void loginRenewsTheSessionIdAndLogoutExpiresTheCookie() throws Exception {
        approvedUser("fulano.tal", "fulano@example.com", PASSWORD);
        HttpResponse<String> csrfResponse = send("GET", "/api/v1/auth/csrf", null, null, null);
        String anonymousCookie = cookiePair(setCookie(csrfResponse));
        String csrf = objectMapper.readTree(csrfResponse.body()).get("token").asText();

        HttpResponse<String> login = send("POST", "/api/v1/auth/login", anonymousCookie, csrf,
                objectMapper.writeValueAsString(Map.of("identifier", "fulano.tal", "password", PASSWORD)));

        assertThat(login.statusCode()).isEqualTo(200);
        String loggedCookie = cookiePair(setCookie(login));
        assertThat(loggedCookie).isNotEqualTo(anonymousCookie);
        JsonNode body = objectMapper.readTree(login.body());
        String newCsrf = body.get("csrf").get("token").asText();
        assertThat(send("GET", "/api/v1/auth/me", loggedCookie, null, null).statusCode()).isEqualTo(200);
        // o identificador de antes do login não vale mais (fixação de sessão)
        assertThat(send("GET", "/api/v1/auth/me", anonymousCookie, null, null).statusCode()).isEqualTo(401);

        HttpResponse<String> logout = send("POST", "/api/v1/auth/logout", loggedCookie, newCsrf, null);

        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(setCookie(logout)).contains("Max-Age=0").contains("HttpOnly").contains("Secure")
                .contains("SameSite=Lax");
        assertThat(send("GET", "/api/v1/auth/me", loggedCookie, null, null).statusCode()).isEqualTo(401);
    }
}
