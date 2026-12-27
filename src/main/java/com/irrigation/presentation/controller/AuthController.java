package com.irrigation.presentation.controller;

import com.irrigation.application.auth.AuthenticatedUser;
import com.irrigation.application.auth.CurrentUser;
import com.irrigation.application.auth.LoginAttemptLimiter;
import com.irrigation.presentation.dto.CsrfResponse;
import com.irrigation.presentation.dto.CurrentUserResponse;
import com.irrigation.presentation.dto.LoginRequest;
import com.irrigation.presentation.dto.LoginResponse;
import com.irrigation.presentation.security.ClientIpResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/**
 * Autenticação por sessão (Req 1, 4.5, 5.1). Login por JSON, sem redirecionamento.
 *
 * <p>Falhas de login respondem 401 com mensagem genérica e igual para conta inexistente, senha incorreta,
 * solicitação pendente e rejeitada. O limitador de tentativas roda antes da autenticação (429).
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Autenticação", description = "Login por sessão, token CSRF, usuário atual e logout")
public class AuthController {

    private static final String GENERIC_FAILURE = "Credenciais inválidas";

    private final AuthenticationManager authenticationManager;
    private final LoginAttemptLimiter limiter;
    private final CurrentUser currentUser;
    private final CsrfTokenRepository csrfTokenRepository;
    private final SecurityContextRepository securityContextRepository;
    private final ClientIpResolver clientIpResolver;
    private final String cookieName;
    private final String cookiePath;
    private final boolean cookieSecure;
    private final String cookieSameSite;

    public AuthController(AuthenticationManager authenticationManager, LoginAttemptLimiter limiter,
                          CurrentUser currentUser, CsrfTokenRepository csrfTokenRepository,
                          SecurityContextRepository securityContextRepository, ClientIpResolver clientIpResolver,
                          @Value("${server.servlet.session.cookie.name:JSESSIONID}") String cookieName,
                          @Value("${server.servlet.session.cookie.path:/}") String cookiePath,
                          @Value("${server.servlet.session.cookie.secure:false}") boolean cookieSecure,
                          @Value("${server.servlet.session.cookie.same-site:}") String cookieSameSite) {
        this.authenticationManager = authenticationManager;
        this.limiter = limiter;
        this.currentUser = currentUser;
        this.csrfTokenRepository = csrfTokenRepository;
        this.securityContextRepository = securityContextRepository;
        this.clientIpResolver = clientIpResolver;
        this.cookieName = cookieName;
        this.cookiePath = cookiePath;
        this.cookieSecure = cookieSecure;
        this.cookieSameSite = cookieSameSite;
    }

    @GetMapping("/csrf")
    @SecurityRequirements
    @Operation(summary = "Obtém o token CSRF da sessão",
            description = "Público. Cria a sessão se ainda não existir. Envie o token no cabeçalho indicado em "
                    + "headerName nas requisições POST, PUT, PATCH e DELETE.")
    @ApiResponse(responseCode = "200", description = "Token CSRF e nome do cabeçalho")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    @PostMapping("/login")
    @SecurityRequirement(name = "csrfHeader")
    @Operation(summary = "Autentica por email ou nome de usuário",
            description = "Exige o token CSRF. Cria a sessão (cookie HttpOnly) e devolve o usuário e o novo token CSRF.")
    @ApiResponse(responseCode = "200", description = "Autenticado")
    @ApiResponse(responseCode = "400", description = "Corpo inválido")
    @ApiResponse(responseCode = "401", description = "Credenciais inválidas (mensagem igual em todos os casos)")
    @ApiResponse(responseCode = "403", description = "Token CSRF ausente ou inválido")
    @ApiResponse(responseCode = "429", description = "Tentativas demais; veja o cabeçalho Retry-After")
    public LoginResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
                               HttpServletResponse response) {
        String identifier = body.identifier().strip().toLowerCase(Locale.ROOT);
        String ip = clientIpResolver.resolve(request);
        limiter.assertAllowed(identifier, ip);

        Authentication authenticated;
        try {
            authenticated = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(identifier, body.password()));
        } catch (AuthenticationException e) {
            limiter.recordFailure(identifier, ip);
            throw new BadCredentialsException(GENERIC_FAILURE);
        }
        limiter.recordSuccess(identifier, ip);

        // Nova sessão contra fixação de sessão e novo token CSRF, pois o anterior era do visitante anônimo.
        request.getSession(true);
        request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authenticated);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        CsrfToken csrf = csrfTokenRepository.generateToken(request);
        csrfTokenRepository.saveToken(csrf, request, response);

        AuthenticatedUser user = currentUser.get();
        return new LoginResponse(user.username(), user.fullName(), user.email(), sortedRoles(user),
                new CsrfResponse(csrf.getHeaderName(), csrf.getToken()));
    }

    @GetMapping("/me")
    @Operation(summary = "Consulta a sessão atual", description = "Dados mínimos do usuário autenticado.")
    @ApiResponse(responseCode = "200", description = "Usuário autenticado")
    @ApiResponse(responseCode = "401", description = "Sem sessão válida")
    public CurrentUserResponse me() {
        AuthenticatedUser user = currentUser.get();
        return new CurrentUserResponse(user.username(), user.fullName(), user.email(), sortedRoles(user));
    }

    @PostMapping("/logout")
    @SecurityRequirement(name = "csrfHeader")
    @Operation(summary = "Encerra a sessão",
            description = "Exige o token CSRF. Invalida a sessão e expira o cookie. Responde 204 também sem sessão ativa.")
    @ApiResponse(responseCode = "204", description = "Sessão encerrada")
    @ApiResponse(responseCode = "403", description = "Token CSRF ausente ou inválido")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, expiredSessionCookie().toString())
                .build();
    }

    /** Cookie de sessão vencido, com os mesmos atributos do cookie emitido, para o navegador o descartar. */
    private ResponseCookie expiredSessionCookie() {
        ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(cookieName, "")
                .path(cookiePath)
                .maxAge(0)
                .httpOnly(true)
                .secure(cookieSecure);
        if (!cookieSameSite.isBlank()) {
            String value = cookieSameSite.strip().toLowerCase(Locale.ROOT);
            cookie.sameSite(Character.toUpperCase(value.charAt(0)) + value.substring(1));
        }
        return cookie.build();
    }

    private static List<String> sortedRoles(AuthenticatedUser user) {
        return user.roles().stream().sorted().toList();
    }
}
