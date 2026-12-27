package com.irrigation.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountRole;
import com.irrigation.domain.model.enums.AccountStatus;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.domain.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base dos testes de segurança. {@link #anon} é um {@code MockMvc} SEM usuário nem CSRF por padrão (o
 * {@code mvc} injetado nos demais testes já vem autenticado, veja {@link AuthenticatedMockMvcConfig}).
 * Os helpers criam contas reais no banco e fazem login de verdade, com sessão e token CSRF.
 */
public abstract class SecurityIntegrationTest extends PostgresIntegrationTest {

    protected static final String PASSWORD = "senha-de-teste-123";

    @Autowired
    protected WebApplicationContext webApplicationContext;
    @Autowired
    protected AccountRepository accounts;
    @Autowired
    protected PasswordEncoder passwordEncoder;
    @Autowired
    protected ObjectMapper objectMapper;

    @Override
    protected boolean seedTestAccounts() {
        return false;
    }

    protected MockMvc anon;

    @BeforeEach
    void buildAnonymousMockMvc() {
        anon = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    /** Sessão do navegador: o objeto de sessão e o token CSRF vigente. */
    public static final class Browser {
        public MockHttpSession session;
        public String csrfToken;
    }

    protected Account approvedUser(String username, String email, String password) {
        return save(new Account(UUID.randomUUID(), "Fulano de Tal", EmailAddress.of(email),
                PhoneNumber.of("11912345678"), Gender.MALE, Username.of(username), passwordEncoder.encode(password),
                AccountStatus.APPROVED, Set.of(AccountRole.USER), Instant.now(), null, null));
    }

    protected Account approvedAdmin(String username, String email, String password) {
        return save(new Account(UUID.randomUUID(), "Administrador Agrofluxo", EmailAddress.of(email), null, null,
                Username.of(username), passwordEncoder.encode(password), AccountStatus.APPROVED,
                Set.of(AccountRole.ADMIN, AccountRole.USER), Instant.now(), null, null));
    }

    protected Account pendingUser(String username, String email, String password) {
        return save(Account.request(UUID.randomUUID(), "Fulano de Tal", EmailAddress.of(email),
                PhoneNumber.of("11912345678"), Gender.FEMALE, Username.of(username), passwordEncoder.encode(password)));
    }

    protected Account rejectedUser(String username, String email) {
        return save(new Account(UUID.randomUUID(), "Fulano de Tal", EmailAddress.of(email),
                PhoneNumber.of("11912345678"), Gender.FEMALE, Username.of(username), null, AccountStatus.REJECTED,
                Set.of(AccountRole.USER), Instant.now(), null, "motivo"));
    }

    private Account save(Account account) {
        return accounts.save(account);
    }

    /** Visitante anônimo com sessão e token CSRF, como o frontend antes do login. */
    protected Browser visitor() throws Exception {
        MvcResult result = anon.perform(get("/api/v1/auth/csrf")).andReturn();
        Browser browser = new Browser();
        browser.session = (MockHttpSession) result.getRequest().getSession(false);
        browser.csrfToken = json(result).get("token").asText();
        return browser;
    }

    protected MvcResult attemptLogin(Browser browser, String identifier, String password) throws Exception {
        return anon.perform(post("/api/v1/auth/login")
                        .session(browser.session)
                        .header("X-CSRF-TOKEN", browser.csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "identifier", identifier, "password", password))))
                .andReturn();
    }

    /** Login com sucesso: devolve o navegador já com a sessão autenticada e o token CSRF novo. */
    protected Browser loginAs(String identifier, String password) throws Exception {
        Browser browser = visitor();
        MvcResult result = attemptLogin(browser, identifier, password);
        if (result.getResponse().getStatus() != 200) {
            throw new AssertionError("login falhou: " + result.getResponse().getStatus() + " "
                    + result.getResponse().getContentAsString());
        }
        browser.session = (MockHttpSession) result.getRequest().getSession(false);
        browser.csrfToken = json(result).get("csrf").get("token").asText();
        return browser;
    }

    protected JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
