package com.irrigation.application.auth;

/**
 * Não há usuário autenticado onde um é necessário. Mapeia para HTTP 401. Em operação normal o filtro de
 * segurança já recusou a requisição antes; esta exceção protege contra uso fora de uma requisição autenticada.
 */
public class NotAuthenticatedException extends RuntimeException {

    public NotAuthenticatedException() {
        super("Autenticação necessária");
    }
}
