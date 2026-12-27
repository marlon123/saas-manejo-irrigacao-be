package com.irrigation.support;

import com.irrigation.application.auth.CurrentUser;
import com.irrigation.infrastructure.security.AccountUserDetails;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Usuários simulados dos testes. O proprietário padrão dos dados de negócio nos testes de integração é
 * {@link #USER}; {@link #ADMIN} serve às rotas administrativas e aos detalhes do health.
 */
public final class TestUsers {

    public static final AccountUserDetails USER = new AccountUserDetails(
            UUID.fromString("00000000-0000-0000-0000-000000000001"), "usuario.teste", "Usuário Teste",
            "usuario@teste.com", "{noop}nao-usado", List.of("USER"));

    public static final AccountUserDetails ADMIN = new AccountUserDetails(
            UUID.fromString("00000000-0000-0000-0000-000000000002"), "admin.teste", "Administrador Teste",
            "admin@teste.com", "{noop}nao-usado", List.of("ADMIN", "USER"));

    private TestUsers() {
    }

    /** Porta {@link CurrentUser} fixa no usuário informado, para os testes unitários dos serviços. */
    public static CurrentUser currentUser(AccountUserDetails user) {
        return new FixedCurrentUser(user);
    }

    /** {@link CurrentUser} do usuário comum padrão ({@link #USER}). */
    public static CurrentUser currentUser() {
        return currentUser(USER);
    }

    /**
     * Grava no banco as contas dos usuários simulados (o proprietário dos dados tem chave estrangeira para
     * {@code accounts}). Idempotente.
     */
    public static void insertAccounts(JdbcTemplate jdbc) {
        for (AccountUserDetails user : allSimulated()) {
            jdbc.update("INSERT INTO accounts (id, full_name, email, phone, gender, username, password_hash, status, "
                    + "decided_at) VALUES (?, ?, ?, '11912345678', 'MALE', ?, '{noop}nao-usado', 'APPROVED', "
                    + "now()) ON CONFLICT DO NOTHING", user.getId(), user.getFullName(), user.getEmail(),
                    user.getUsername());
            for (String role : user.getRoleNames()) {
                jdbc.update("INSERT INTO account_roles (account_id, role) VALUES (?, ?) ON CONFLICT DO NOTHING",
                        user.getId(), role);
            }
        }
    }

    /**
     * Faz as tabelas de negócio usarem {@link #USER} como proprietário quando um teste insere linhas por SQL
     * sem informar {@code owner_id}. Só afeta o banco dos testes.
     */
    public static void defaultOwnerToUser(JdbcTemplate jdbc) {
        for (String table : new String[] {"areas", "crops", "soil_profiles"}) {
            jdbc.execute("ALTER TABLE " + table + " ALTER COLUMN owner_id SET DEFAULT '" + USER.getId() + "'::uuid");
        }
    }

    private static List<AccountUserDetails> allSimulated() {
        List<AccountUserDetails> all = new java.util.ArrayList<>(List.of(USER, ADMIN));
        for (int i = 1; i <= 5; i++) {
            all.add(otherUser(i));
        }
        return all;
    }

    /** Outro usuário comum, para os testes de isolamento. */
    public static AccountUserDetails otherUser(int number) {
        return new AccountUserDetails(
                UUID.fromString("00000000-0000-0000-0000-0000000001" + String.format("%02d", number)),
                "outro.usuario" + number, "Outro Usuário " + number, "outro" + number + "@teste.com",
                "{noop}nao-usado", List.of("USER"));
    }
}
