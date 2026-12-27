package com.irrigation.presentation.controller;

import com.irrigation.application.service.AccessRequestService;
import com.irrigation.presentation.dto.AccessRequestRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Solicitação pública de acesso (Req 2.1 a 2.6). A resposta é a mesma para email novo e para email já
 * cadastrado, sem corpo, para não permitir descobrir quem tem conta. O nome de usuário gerado não é devolvido.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Autenticação", description = "Login por sessão, token CSRF, usuário atual e logout")
public class AccessRequestController {

    private final AccessRequestService service;

    public AccessRequestController(AccessRequestService service) {
        this.service = service;
    }

    @PostMapping("/access-requests")
    @SecurityRequirement(name = "csrfHeader")
    @Operation(summary = "Solicita acesso ao sistema",
            description = "Público, mas exige o token CSRF (GET /api/v1/auth/csrf). Grava a solicitação como pendente; "
                    + "um administrador a aprova ou rejeita. Não cria sessão. A resposta 202 é igual para email novo e "
                    + "para email já cadastrado. A pessoa entra com o email depois da aprovação.")
    @ApiResponse(responseCode = "202", description = "Solicitação recebida (sem corpo)")
    @ApiResponse(responseCode = "400", description = "Dados inválidos, com violations[] por campo")
    @ApiResponse(responseCode = "403", description = "Token CSRF ausente ou inválido")
    public ResponseEntity<Void> request(@RequestBody AccessRequestRequest body) {
        service.request(new AccessRequestService.RequestCommand(
                body.fullName(), body.email(), body.gender(), body.phone(), body.password()));
        return ResponseEntity.accepted().build();
    }
}
