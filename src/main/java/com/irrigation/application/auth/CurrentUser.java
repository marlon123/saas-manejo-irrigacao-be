package com.irrigation.application.auth;

import java.util.UUID;

/**
 * Porta pela qual a aplicação conhece o usuário autenticado (Req 7.2). A aplicação nunca lê o
 * {@code SecurityContext}: a infraestrutura implementa esta porta. O proprietário dos dados vem sempre
 * daqui, nunca do payload (Req 3.2).
 */
public interface CurrentUser {

    /**
     * @throws NotAuthenticatedException se não houver usuário autenticado na requisição
     */
    AuthenticatedUser get();

    /**
     * @throws NotAuthenticatedException se não houver usuário autenticado na requisição
     */
    default UUID ownerId() {
        return get().id();
    }
}
