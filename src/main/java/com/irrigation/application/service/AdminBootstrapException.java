package com.irrigation.application.service;

/**
 * A inicialização não pôde provisionar o administrador (Req 6.2). A mensagem nomeia a variável de
 * ambiente com problema e nunca contém a senha.
 */
public class AdminBootstrapException extends IllegalStateException {

    public AdminBootstrapException(String message) {
        super(message);
    }
}
