package com.irrigation.presentation.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import java.io.IOException;

/**
 * Respostas 401 e 403 geradas pelos filtros de segurança, no envelope Problem Details
 * ({@code application/problem+json}) do restante da API (Req 5.2, 5.3). Sem {@code WWW-Authenticate}
 * (o navegador não abre diálogo de senha), sem redirecionamento, sem stack trace nem ID de sessão.
 */
public class ProblemSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    public static final String TITLE_UNAUTHENTICATED = "Não autenticado";
    public static final String DETAIL_UNAUTHENTICATED = "Autenticação necessária ou sessão expirada.";
    public static final String TITLE_FORBIDDEN = "Acesso negado";
    public static final String DETAIL_FORBIDDEN = "Você não tem permissão para esta operação.";
    public static final String DETAIL_CSRF = "Token CSRF ausente ou inválido.";

    private static final Logger log = LoggerFactory.getLogger(ProblemSecurityHandlers.class);

    private final ObjectMapper objectMapper;

    public ProblemSecurityHandlers(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        write(response, HttpStatus.UNAUTHORIZED, TITLE_UNAUTHENTICATED, DETAIL_UNAUTHENTICATED,
                ProblemCodes.UNAUTHENTICATED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        boolean csrf = accessDeniedException instanceof CsrfException;
        log.warn("Acesso negado [{}] {} {}", csrf ? "csrf" : "papel", request.getMethod(), request.getRequestURI());
        write(response, HttpStatus.FORBIDDEN, TITLE_FORBIDDEN, csrf ? DETAIL_CSRF : DETAIL_FORBIDDEN,
                csrf ? ProblemCodes.CSRF_INVALID : ProblemCodes.ACCESS_DENIED);
    }

    private void write(HttpServletResponse response, HttpStatus status, String title, String detail, String code)
            throws IOException {
        if (response.isCommitted()) {
            return;
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setProperty(ProblemCodes.PROPERTY, code);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
