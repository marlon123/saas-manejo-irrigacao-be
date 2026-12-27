package com.irrigation.presentation.controller;

import com.irrigation.application.service.AccessRequestService;
import com.irrigation.application.service.AccessRequestService.AccessRequestView;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.presentation.dto.AccessRequestResponse;
import com.irrigation.presentation.dto.PagedResponse;
import com.irrigation.presentation.dto.RejectAccessRequestRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Administração das solicitações de acesso (Req 2.7, 2.8). Só {@code ROLE_ADMIN}. O administrador avisa o
 * solicitante por fora do sistema, usando o telefone da lista.
 */
@RestController
@RequestMapping("/api/v1/admin/access-requests")
@Tag(name = "Administração de acesso", description = "Lista, aprova e rejeita solicitações de acesso (ROLE_ADMIN)")
public class AdminAccessRequestController {

    private final AccessRequestService service;

    public AdminAccessRequestController(AccessRequestService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lista solicitações de acesso de forma paginada",
            description = "Da mais nova para a mais antiga. Sem status, lista todas.")
    @ApiResponse(responseCode = "200", description = "Página de solicitações")
    @ApiResponse(responseCode = "400", description = "Status, página ou tamanho inválido")
    public PagedResponse<AccessRequestResponse> list(
            @Parameter(description = "PENDING, APPROVED ou REJECTED") @RequestParam(required = false) String status,
            @Parameter(description = "Número da página, iniciando em 0") @RequestParam(required = false) Integer page,
            @Parameter(description = "Tamanho da página, de 1 a 100") @RequestParam(required = false) Integer size) {
        return PagedResponse.from(service.list(status, page, size), AdminAccessRequestController::toResponse);
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Aprova uma solicitação pendente",
            description = "Depois disso a pessoa consegue entrar com o email e a senha que informou.")
    @ApiResponse(responseCode = "200", description = "Solicitação aprovada")
    @ApiResponse(responseCode = "404", description = "Solicitação inexistente")
    @ApiResponse(responseCode = "422", description = "A solicitação não está pendente")
    public AccessRequestResponse approve(@PathVariable UUID id) {
        return toResponse(service.approve(id));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Rejeita uma solicitação pendente",
            description = "Aceita um motivo opcional e descarta o hash da senha. O email fica livre para nova solicitação.")
    @ApiResponse(responseCode = "200", description = "Solicitação rejeitada")
    @ApiResponse(responseCode = "400", description = "Motivo com mais de 500 caracteres")
    @ApiResponse(responseCode = "404", description = "Solicitação inexistente")
    @ApiResponse(responseCode = "422", description = "A solicitação não está pendente")
    public AccessRequestResponse reject(@PathVariable UUID id,
                                        @RequestBody(required = false) RejectAccessRequestRequest body) {
        return toResponse(service.reject(id, body == null ? null : body.reason()));
    }

    private static AccessRequestResponse toResponse(AccessRequestView view) {
        return new AccessRequestResponse(view.id(), view.fullName(), view.email(), view.phone(),
                genderLabel(view.gender()), view.username(), view.status().name(), view.createdAt(),
                view.decidedAt(), view.rejectionReason());
    }

    private static String genderLabel(Gender gender) {
        if (gender == null) {
            return null;
        }
        return gender == Gender.MALE ? "Masculino" : "Feminino";
    }
}
