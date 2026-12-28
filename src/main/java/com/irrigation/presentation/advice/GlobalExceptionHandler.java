package com.irrigation.presentation.advice;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.irrigation.application.auth.NotAuthenticatedException;
import com.irrigation.application.auth.TooManyLoginAttemptsException;
import com.irrigation.application.validation.FieldViolation;
import com.irrigation.presentation.security.ProblemCodes;
import com.irrigation.application.validation.ValidationFailedException;
import com.irrigation.domain.calculation.exception.DuplicateMethodologyException;
import com.irrigation.domain.calculation.exception.InvalidCalculationInputException;
import com.irrigation.domain.calculation.exception.MethodologyNotAvailableException;
import com.irrigation.domain.exception.BusinessRuleException;
import com.irrigation.domain.exception.ConflictException;
import com.irrigation.domain.exception.EntityNotFoundException;
import com.irrigation.domain.exception.ImmutableRecordException;
import com.irrigation.domain.exception.PreconditionsNotMetException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;

/**
 * Converte toda exceção em uma resposta RFC 7807 ({@code application/problem+json}) (Req 6.10, 7).
 *
 * <ul>
 *   <li>400 — entrada inválida, com a extensão {@code violations[]} (campo + mensagem)</li>
 *   <li>404 — recurso inexistente</li>
 *   <li>409 — conflito (ex.: processamento em andamento para a mesma área)</li>
 *   <li>422 — violação de regra de negócio (inclui pré-condições não atendidas e registro imutável)</li>
 *   <li>500 — erro inesperado, com detalhe genérico (sem stack trace nem detalhes internos)</li>
 * </ul>
 *
 * <p>Toda exceção é registrada em log com tipo, mensagem e stack trace (Req 7.5).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String TITLE_INVALID = "Dados inválidos";
    static final String TITLE_NOT_FOUND = "Recurso não encontrado";
    static final String TITLE_BUSINESS_RULE = "Violação de regra de negócio";
    static final String TITLE_CONFLICT = "Conflito";
    static final String TITLE_UNAUTHENTICATED = "Não autenticado";
    static final String DETAIL_UNAUTHENTICATED = "Credenciais inválidas ou autenticação necessária.";
    static final String TITLE_FORBIDDEN = "Acesso negado";
    static final String DETAIL_FORBIDDEN = "Você não tem permissão para esta operação.";
    static final String TITLE_TOO_MANY_REQUESTS = "Muitas tentativas";
    static final String TITLE_UNEXPECTED = "Erro interno do servidor";
    static final String DETAIL_UNEXPECTED = "Ocorreu um erro inesperado. Tente novamente mais tarde.";

    // ------------------------------------------------------------------ 400

    @ExceptionHandler(ValidationFailedException.class)
    public ResponseEntity<Object> handleValidationFailed(ValidationFailedException ex) {
        return problem(ex, HttpStatus.BAD_REQUEST, TITLE_INVALID,
                "A requisição contém dados inválidos.", ex.getViolations());
    }

    @ExceptionHandler(InvalidCalculationInputException.class)
    public ResponseEntity<Object> handleInvalidCalculationInput(InvalidCalculationInputException ex) {
        List<FieldViolation> violations = ex.getInvalidParameters().stream()
                .map(p -> new FieldViolation(p, "ausente ou fora do intervalo válido"))
                .toList();
        return problem(ex, HttpStatus.BAD_REQUEST, TITLE_INVALID,
                "Os parâmetros de cálculo informados são inválidos.", violations);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex) {
        List<FieldViolation> violations = ex.getConstraintViolations().stream()
                .map(v -> new FieldViolation(lastSegment(v.getPropertyPath().toString()), v.getMessage()))
                .toList();
        return problem(ex, HttpStatus.BAD_REQUEST, TITLE_INVALID,
                "A requisição contém dados inválidos.", violations);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> violations = new java.util.ArrayList<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(e -> violations.add(new FieldViolation(e.getField(), e.getDefaultMessage())));
        ex.getBindingResult().getGlobalErrors()
                .forEach(e -> violations.add(new FieldViolation(e.getObjectName(), e.getDefaultMessage())));
        return problem(ex, HttpStatus.BAD_REQUEST, TITLE_INVALID,
                "A requisição contém dados inválidos.", violations);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> violations = List.of();
        if (ex.getCause() instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            violations = List.of(new FieldViolation(jsonPath(mapping), "valor inválido ou de tipo incorreto"));
        }
        // Não repassa a mensagem do Jackson: ela expõe detalhes internos de classes.
        return problem(ex, HttpStatus.BAD_REQUEST, TITLE_INVALID,
                "O corpo da requisição está ausente, malformado ou contém valores inválidos.", violations);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String field = "parâmetro";
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            field = mismatch.getName();
        } else if (ex.getPropertyName() != null) {
            field = ex.getPropertyName();
        }
        return problem(ex, HttpStatus.BAD_REQUEST, TITLE_INVALID,
                "A requisição contém um parâmetro com formato inválido.",
                List.of(new FieldViolation(field, "valor com formato inválido")));
    }

    // ------------------------------------------------------------------ 404

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<Object> handleNotFound(EntityNotFoundException ex) {
        return problem(ex, HttpStatus.NOT_FOUND, TITLE_NOT_FOUND, ex.getMessage(), null);
    }

    // ------------------------------------------------------------------ 422

    @ExceptionHandler({
            BusinessRuleException.class,
            MethodologyNotAvailableException.class,
            DuplicateMethodologyException.class})
    public ResponseEntity<Object> handleBusinessRule(RuntimeException ex) {
        return problem(ex, HttpStatus.UNPROCESSABLE_ENTITY, TITLE_BUSINESS_RULE, ex.getMessage(), null);
    }

    /**
     * Pré-condições do balanço hídrico não atendidas (Req 11.5). Mais específico que
     * {@link BusinessRuleException}, portanto prevalece sobre o handler genérico.
     */
    @ExceptionHandler(PreconditionsNotMetException.class)
    public ResponseEntity<Object> handlePreconditionsNotMet(PreconditionsNotMetException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
        problem.setTitle(TITLE_BUSINESS_RULE);
        problem.setProperty("date", ex.getDate().toString());
        problem.setProperty("preconditions", ex.getPreconditions().stream()
                .map(p -> new PreconditionView(p.code().name(), p.message(), p.fields()))
                .toList());
        logException(ex, HttpStatus.UNPROCESSABLE_ENTITY);
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    /** Registro imutável (Req 13.8). Mais específico que {@link BusinessRuleException}. */
    @ExceptionHandler(ImmutableRecordException.class)
    public ResponseEntity<Object> handleImmutableRecord(ImmutableRecordException ex) {
        return problem(ex, HttpStatus.UNPROCESSABLE_ENTITY, TITLE_BUSINESS_RULE, ex.getMessage(), null);
    }

    // ------------------------------------------------------------------ 409

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Object> handleConflict(ConflictException ex) {
        return problem(ex, HttpStatus.CONFLICT, TITLE_CONFLICT, ex.getMessage(), null);
    }

    // ------------------------------------------------------------ 401, 403 e 429 (Req 1.6, 5)

    /**
     * Falha de autenticação (login inválido ou exceção de segurança que chegou ao MVC). Mensagem genérica e
     * igual para todos os casos, para não revelar se a conta existe. Sem stack trace no log.
     */
    @ExceptionHandler({AuthenticationException.class, NotAuthenticatedException.class})
    public ResponseEntity<Object> handleUnauthenticated(RuntimeException ex) {
        log.warn("Autenticação recusada [{}]", ex.getClass().getSimpleName());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, DETAIL_UNAUTHENTICATED);
        problem.setTitle(TITLE_UNAUTHENTICATED);
        problem.setProperty(ProblemCodes.PROPERTY,
                ex instanceof AuthenticationException ? ProblemCodes.INVALID_CREDENTIALS : ProblemCodes.UNAUTHENTICATED);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    /** Papel insuficiente que chegou ao MVC. Sem isso, o handler de {@code Exception} responderia 500. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex) {
        log.warn("Acesso negado [{}]", ex.getClass().getSimpleName());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, DETAIL_FORBIDDEN);
        problem.setTitle(TITLE_FORBIDDEN);
        problem.setProperty(ProblemCodes.PROPERTY, ProblemCodes.ACCESS_DENIED);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    /** Login bloqueado por tentativas demais, com {@code Retry-After} em segundos. */
    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ResponseEntity<Object> handleTooManyLoginAttempts(TooManyLoginAttemptsException ex) {
        log.warn("Login bloqueado por tentativas demais; nova tentativa em {} s", seconds(ex));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
        problem.setTitle(TITLE_TOO_MANY_REQUESTS);
        problem.setProperty(ProblemCodes.PROPERTY, ProblemCodes.TOO_MANY_LOGIN_ATTEMPTS);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds(ex)))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private static long seconds(TooManyLoginAttemptsException ex) {
        long seconds = ex.getRetryAfter().toSeconds();
        return ex.getRetryAfter().minusSeconds(seconds).isZero() ? Math.max(seconds, 1) : seconds + 1;
    }

    // ------------------------------------------------------------------ 500

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex) {
        return problem(ex, HttpStatus.INTERNAL_SERVER_ERROR, TITLE_UNEXPECTED, DETAIL_UNEXPECTED, null);
    }

    // ------------------------------------------------------- demais erros do Spring (405, 415, ...)

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        logException(ex, statusCode);
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    // ------------------------------------------------------------------ auxiliares

    private ResponseEntity<Object> problem(
            Exception ex, HttpStatusCode status, String title, String detail, @Nullable List<FieldViolation> violations) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        if (violations != null && !violations.isEmpty()) {
            problem.setProperty("violations", violations);
        }
        logException(ex, status);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private void logException(Exception ex, HttpStatusCode status) {
        if (status.is5xxServerError()) {
            log.error("Erro inesperado [{}]: {}", ex.getClass().getName(), ex.getMessage(), ex);
        } else {
            log.warn("Requisição rejeitada [{}] ({}): {}", ex.getClass().getName(), status.value(), ex.getMessage(), ex);
        }
    }

    /** Item da extensão {@code preconditions[]} da resposta 422. */
    record PreconditionView(String code, String message, List<String> fields) {
    }

    private static String lastSegment(String path) {
        int dot = path.lastIndexOf('.');
        return dot >= 0 ? path.substring(dot + 1) : path;
    }

    private static String jsonPath(JsonMappingException ex) {
        StringBuilder path = new StringBuilder();
        for (JsonMappingException.Reference ref : ex.getPath()) {
            if (ref.getFieldName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(ref.getFieldName());
            } else if (ref.getIndex() >= 0) {
                path.append('[').append(ref.getIndex()).append(']');
            }
        }
        return path.toString();
    }
}
