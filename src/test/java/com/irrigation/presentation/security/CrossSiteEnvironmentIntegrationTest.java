package com.irrigation.presentation.security;

import com.irrigation.support.SecurityIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ambiente com frontend e API em sites diferentes (por exemplo {@code https://app.exemplo.com} e a API em outro
 * domínio registrável): cookie {@code SameSite=None; Secure}, CORS só para a origem do frontend, com credenciais, e
 * nenhuma outra origem aceita. É o cenário de risco descrito no README (cookies de terceiros): aqui se verifica só
 * o que o backend controla.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.same-site=none",
        "server.servlet.session.cookie.secure=true",
        "app.security.cors.allowed-origins=https://app.exemplo.com"})
class CrossSiteEnvironmentIntegrationTest extends SecurityIntegrationTest {

    private static final String FRONTEND = "https://app.exemplo.com";

    @LocalServerPort
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String path, String origin) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20)).method(method, HttpRequest.BodyPublishers.noBody());
        if (origin != null) {
            request.header("Origin", origin);
        }
        if ("OPTIONS".equals(method)) {
            request.header("Access-Control-Request-Method", "POST");
            request.header("Access-Control-Request-Headers", "content-type,x-csrf-token");
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void sessionCookieIsSameSiteNoneAndSecure() throws Exception {
        HttpResponse<String> response = send("GET", "/api/v1/auth/csrf", FRONTEND);

        String cookie = response.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("AGROFLUXO_SESSION=")).findFirst().orElseThrow();
        assertThat(cookie).contains("SameSite=None").contains("Secure").contains("HttpOnly");
    }

    @Test
    void onlyTheFrontendOriginGetsCorsWithCredentials() throws Exception {
        HttpResponse<String> allowed = send("OPTIONS", "/api/v1/auth/login", FRONTEND);
        HttpResponse<String> other = send("OPTIONS", "/api/v1/auth/login", "https://outro-site.example");
        HttpResponse<String> local = send("OPTIONS", "/api/v1/auth/login", "http://localhost:5173");

        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(FRONTEND);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Headers").orElse("").toLowerCase())
                .contains("x-csrf-token");
        for (HttpResponse<String> refused : new HttpResponse[] {other, local}) {
            assertThat(refused.statusCode()).isEqualTo(403);
            assertThat(refused.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        }
    }

    @Test
    void simpleCrossOriginRequestFromTheFrontendCarriesTheCorsHeaders() throws Exception {
        HttpResponse<String> response = send("GET", "/api/v1/auth/csrf", FRONTEND);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains(FRONTEND);
        assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
    }
}
