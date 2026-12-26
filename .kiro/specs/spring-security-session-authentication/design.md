# Design

## Contexto e arquitetura

O backend usa Java 21, Spring Boot 3.3.5, Gradle Kotlin DSL, PostgreSQL e arquitetura em camadas (`domain`, `application`, `infrastructure`, `presentation`), protegida por regras de ArchUnit. A autenticação integra-se a essa estrutura:

- **Domínio:** modelo de conta e solicitação, sem Spring.
- **Aplicação:** casos de uso (solicitar acesso, decidir solicitação, bootstrap do administrador) e a porta `CurrentUser`, que entrega o `ownerId` do usuário autenticado. A aplicação nunca lê o `SecurityContext`.
- **Infraestrutura:** persistência JPA/Flyway e a implementação de `CurrentUser` sobre o `SecurityContextHolder`; `UserDetailsService`; limitador de tentativas.
- **Apresentação:** `SecurityFilterChain`, controllers de autenticação e administração, handlers de 401/403.

Estado do repositório em 26/12/2026: migrações V1 a V13, 991 testes unitários, 297 de integração e 88,97% de cobertura de linha. As próximas migrações são V14 em diante. As specs `center-pivot-irrigation-timing` e `water-balance-plan-chain-independence` estão encerradas e alteraram `management_plans` (V10 a V13). Elas não conflitam com esta spec, mas o plano de manejo é o ponto onde o isolamento mais precisa de cuidado (área, cultura e perfil de solo).

## Modelo de dados

Tabela `accounts` (migração V14):

| Coluna | Observação |
|---|---|
| `id` UUID | PK |
| `full_name`, `email` (normalizado), `phone` (só dígitos), `gender` | `gender` com CHECK `MALE`/`FEMALE` (API: `Masculino`/`Feminino`) |
| `username` | único global (inclui rejeitadas, para nunca reutilizar) |
| `password_hash` | nulo quando `REJECTED` |
| `status` | `PENDING`, `APPROVED`, `REJECTED` (CHECK) |
| `roles` | `USER` e/ou `ADMIN`; tabela filha `account_roles` ou coluna com CHECK |
| `decided_at`, `decided_by`, `rejection_reason` | auditoria da decisão |
| `created_at`, `updated_at` | defaults em UTC e trigger `set_updated_at()` já existente (V3) |

Índices: `UNIQUE (username)` e índice único parcial em `email` com `WHERE status IN ('PENDING','APPROVED')`.

Propriedade dos dados (migração V15): coluna `owner_id UUID` em `areas`, `crops` e `soil_profiles`, com FK para `accounts(id)` (`ON DELETE RESTRICT`) e índice. Os demais recursos herdam pela área. A tabela `crop_stages` herda pela cultura.

Estado dos dados (decisão de 27/12/2026): os dados existentes são fictícios e só existem em bancos locais. A V15 cria `owner_id` já como `NOT NULL`, sem adoção de registros antigos. Um banco local com linhas em `areas`, `crops` ou `soil_profiles` faz a V15 falhar. Nesse caso, recriar o banco (`docker compose down -v`) antes de subir, e o README deve avisar disso. Não há V16.

Não existe unicidade global de nome nas tabelas de negócio (verificado nas migrações V1 a V13), então nenhuma restrição precisa virar `(owner_id, nome)`.

## Autenticação e sessão

- Login por `POST` com JSON `{ "identifier", "password" }`, tratado por controller próprio que usa o `AuthenticationManager` e grava o `SecurityContext` na sessão (`HttpSessionSecurityContextRepository`), com `changeSessionId()` contra fixação. Não usar `formLogin`, que redireciona.
- `AccountUserDetailsService` carrega por email normalizado (se o identificador contém `@`) ou por username, só contas `APPROVED`. Para identificador inexistente ou conta não aprovada, o fluxo executa uma comparação de hash fictícia e devolve a mesma falha, para igualar o tempo de resposta.
- `PasswordEncoder`: `PasswordEncoderFactories.createDelegatingPasswordEncoder()` (BCrypt). Senha limitada a 72 bytes na validação.
- Sessão em memória do contêiner, `server.servlet.session.timeout=30m`. Uma instância apenas. Se a aplicação passar a rodar com mais de uma instância, trocar para Spring Session JDBC (registrar no ADR).
- Cookie: nome `AGROFLUXO_SESSION` (configurável), `HttpOnly`, `Secure` e `SameSite` por propriedades (`server.servlet.session.cookie.*`), com valores por perfil.
- Logout: `POST` com CSRF, invalida a sessão, expira o cookie e responde 204.
- Limite de tentativas: `LoginAttemptLimiter` em memória (janela deslizante por par identificador + IP e por IP), configurado por `app.security.login-throttle.*`. Executa antes da autenticação. Bloqueio responde 429 com `Retry-After`. Escolheu-se o par e não só a conta para um atacante não conseguir travar a conta de terceiros. O estado em memória perde-se ao reiniciar e não vale para várias instâncias (consequência registrada).

## CSRF, CORS e topologia (frontend e API em domínios diferentes)

- Como o JavaScript do frontend não lê cookies do domínio da API, o padrão `CookieCsrfTokenRepository` com `XSRF-TOKEN` não serve. Usa-se `HttpSessionCsrfTokenRepository` com o cabeçalho `X-CSRF-TOKEN`. O token é devolvido por `GET /api/v1/auth/csrf` (público) e na resposta do login, no formato `{ headerName, token }`. O frontend o guarda em memória e o envia em toda requisição que altera dados. O token muda quando a sessão muda (login), então o login devolve o novo.
- `CsrfTokenRequestAttributeHandler` simples (sem BREACH masking de XOR), pois o token trafega no corpo/cabeçalho e não em formulário HTML.
- CORS: `CorsConfigurationSource` lê `app.security.cors.allowed-origins` (lista). Valida na inicialização que não há `*`. `allowCredentials=true`, métodos `GET, POST, PUT, DELETE, OPTIONS`, cabeçalhos `Content-Type, X-CSRF-TOKEN`, `maxAge` configurável. Requisições `OPTIONS` (preflight) passam sem autenticação.
- `SameSite`: preferir domínios do mesmo site (`app.` e `api.` sob o mesmo domínio registrável) com `Lax`. Com sites diferentes, `None; Secure`, sujeito ao bloqueio de cookies de terceiros dos navegadores. **A topologia real (domínios por ambiente) precisa ser confirmada na Fase 0.** O código aceita as duas por propriedade.
- HTTPS: `server.forward-headers-strategy=framework` (atrás de proxy confiável), `requiresSecure()` e HSTS ativos fora do perfil `dev`. O limitador de tentativas só confia em `X-Forwarded-For` se `app.security.trusted-proxy=true`.

## Autorização e isolamento

- `SecurityFilterChain`: `anyRequest().denyAll()` ao final, com liberações explícitas:
  - públicas: `POST /api/v1/auth/login`, `POST /api/v1/auth/access-requests`, `GET /api/v1/auth/csrf`, `GET /api/v1/health`, `GET /actuator/health`; OpenAPI só no perfil `dev`;
  - `ROLE_ADMIN`: `/api/v1/admin/**`;
  - `ROLE_USER`: `/api/v1/**` restante.
- O Actuator hoje usa `show-details: always`. Passa a `never` (ou `when-authorized` com papel admin), pois o endpoint fica público. Os testes `HealthIntegrationTest` e `DatabaseDownHealthIntegrationTest` devem ser conferidos.
- Porta `CurrentUser` (aplicação) com `ownerId()`. Os serviços passam o `ownerId` aos repositórios, e as portas do domínio ganham métodos filtrados por proprietário. Padrão de resolução: toda busca por ID do recurso usa `findByIdAndOwner...`, e ausência vira o mesmo 404 de recurso inexistente.
- Recursos dependentes: resolver a área proprietária antes da operação (`areas` por `id` + `owner_id`). Cultura e perfil de solo têm `owner_id` próprio.
- Plano de manejo: no POST e no PUT, validar `areaId`, `cropId` e `soilProfileId` contra o proprietário. ID alheio é tratado como inexistente, com o mesmo código de resposta que o sistema já usa para ID inexistente nesses campos (conferir no código na tarefa 5.1 e não mudar valores esperados).
- Cálculo de recomendação (`/calculate`), cálculo e reprocessamento de balanço, listagem de recomendações com filtros e a leitura do último dia recomendado: todos validam a área do usuário.
- `ForeignKeyViolationTranslator`: as mensagens continuam sem dados de terceiros, pois as áreas e dependentes consultados já são do próprio usuário.

## Contrato HTTP

Revisado em 27/12/2026 contra os controllers existentes (`/api/v1/...`, substantivos no plural, verbos de ação como `/calculate` e `/reprocess`, `PagedResponse` com página base 0, Problem Details com `violations[]`). Os endpoints de negócio não mudam de rota nem de payload. Mudam só três coisas para o frontend: o cookie de sessão, o cabeçalho `X-CSRF-TOKEN` nas requisições que alteram dados, e as respostas 401, 403 e 404 por proprietário.

### Rotas novas

| Operação | Rota | Acesso | Sucesso |
|---|---|---|---|
| Obter token CSRF | `GET /api/v1/auth/csrf` | público | 200 `{ headerName, token }` |
| Login | `POST /api/v1/auth/login` | público + CSRF | 200, usuário e novo token CSRF |
| Sessão atual | `GET /api/v1/auth/me` | autenticado | 200, dados do usuário |
| Logout | `POST /api/v1/auth/logout` | CSRF | 204 |
| Solicitar acesso | `POST /api/v1/auth/access-requests` | público + CSRF | 202, sem corpo |
| Listar solicitações | `GET /api/v1/admin/access-requests?status=&page=&size=` | `ROLE_ADMIN` | 200 `PagedResponse` |
| Aprovar | `POST /api/v1/admin/access-requests/{id}/approve` | `ROLE_ADMIN` | 200, solicitação atualizada |
| Rejeitar | `POST /api/v1/admin/access-requests/{id}/reject` | `ROLE_ADMIN` | 200, solicitação atualizada |

### Payloads

- **Login (request):** `{ "identifier": "email ou usuário", "password": "..." }`.
- **Login e `me` (response):** `{ "username", "fullName", "email", "roles": ["USER", "ADMIN"] }`. O login acrescenta `csrf: { headerName, token }`. O frontend usa `roles` para decidir se mostra a tela de administração.
- **Solicitação de acesso (request):** `{ "fullName", "email", "gender": "Masculino" | "Feminino", "phone", "password" }`. Resposta 202 sem corpo, igual para email novo e já cadastrado. O nome de usuário gerado não é devolvido (devolvê-lo revelaria se o email já existia). A pessoa entra com o email, e o `username` aparece em `me` e na lista do administrador.
- **Item da lista do administrador:** `{ "id", "fullName", "email", "phone", "gender", "username", "status": "PENDING" | "APPROVED" | "REJECTED", "createdAt", "decidedAt", "rejectionReason" }`. Nunca inclui hash ou senha. O telefone está presente para o administrador avisar a pessoa (decisão da opção A).
- **Rejeição (request):** `{ "reason": "opcional, até 500 caracteres" }`.
- **Erros:** Problem Details como hoje, com `violations[]` no 400.
  - 400 validação (campos da solicitação e do login malformado);
  - 401 login inválido, sem sessão ou sessão expirada;
  - 403 papel insuficiente ou CSRF ausente/inválido;
  - 404 recurso inexistente ou de outro usuário;
  - 422 decisão sobre solicitação que não está pendente;
  - 429 limite de tentativas, com `Retry-After`.

### Fluxo esperado do frontend

1. Ao abrir o app: `GET /auth/me`. 200 mostra o app, 401 mostra o login.
2. Antes do login ou da solicitação de acesso: `GET /auth/csrf` e guardar o token em memória (nunca em `localStorage`).
3. `POST /auth/login`, guardando o token novo da resposta (o token muda no login).
4. Em toda requisição `POST`, `PUT`, `PATCH` e `DELETE`: cabeçalho `X-CSRF-TOKEN`. Todas as chamadas usam credenciais (`fetch` com `credentials: 'include'`, ou `axios` com `withCredentials: true`).
5. Em 401 em qualquer chamada: voltar ao login. Em 403 por CSRF: repetir `GET /auth/csrf` e tentar uma vez.
6. Logout: `POST /auth/logout`, descartar o token e voltar ao login.
7. Em desenvolvimento, o frontend (`http://localhost:5173`) precisa estar em `app.security.cors.allowed-origins`. O cookie da sessão não é separado por porta em `localhost`, então a sessão usa o nome próprio `AGROFLUXO_SESSION`, para não colidir com o `JSESSIONID` de outros apps locais.

### Cuidados de implementação decorrentes da revisão

- **Sem `WWW-Authenticate: Basic`:** `httpBasic` fica desligado, senão o navegador abre o diálogo de usuário e senha em 401.
- **`GlobalExceptionHandler`:** tem um `@ExceptionHandler(Exception.class)` que devolve 500. Exceções do Spring Security (`AccessDeniedException`, `AuthenticationException`) não podem cair nele. A tarefa 3.5 trata isso, com 401 e 403 no mesmo envelope.
- **Rotação do token no login:** o controller de login precisa renovar o token CSRF (o `CsrfAuthenticationStrategy` do Spring só atua nos filtros padrão) e devolver o token novo.
- **`GET /auth/csrf` cria sessão para anônimos:** é necessário porque o token fica na sessão. O risco de consumo de memória por visitantes anônimos é aceito nesta etapa (instância única) e deve ser monitorado.
- **`ConflictException` (409):** já existe no handler. Não é usada nas rotas novas, porque a solicitação duplicada responde 202.
- **OpenAPI:** documentar o esquema de segurança (cookie de sessão e cabeçalho CSRF) e as respostas 401, 403 e 429.

Consequência de produto: sem email, o solicitante não é avisado da aprovação. O administrador o avisa por fora, usando o telefone. Conta pendente e rejeitada falham com a mesma mensagem genérica do login, para não permitir enumeração.

## Bootstrap do administrador

`AdminBootstrap` roda na inicialização, depois do Flyway, em uma transação. Cria `agrofluxo_adm` se não existir (Requisito 6). Lê `AGROFLUXO_ADMIN_EMAIL` e `AGROFLUXO_ADMIN_PASSWORD`, sem valor padrão, e falha com mensagem clara se faltarem e a conta não existir. `AGROFLUXO_ADMIN_PASSWORD_RESET=true` redefine a senha uma única vez (exceção documentada). Os testes de integração fornecem as variáveis por propriedades de teste.

## Estratégia de testes

- **Unitários (JUnit 5, Mockito, jqwik):** geração e colisão do nome de usuário (propriedades: determinismo, formato, unicidade), validação das solicitações, limitador de tentativas, política de senha, status da conta.
- **Integração (PostgreSQL/Testcontainers):** migrações V14 e V15, índices únicos, login válido e inválido (mensagem e tempo), pendente e rejeitada sem acesso, timeout da sessão (timeout reduzido por propriedade de teste), logout, CSRF (ausente e inválido), CORS (origem permitida e não permitida, preflight), 401 e 403 no envelope, 429, bootstrap repetido, e isolamento entre dois usuários em todas as famílias de recurso: áreas, culturas, perfis de solo, planos, dados climáticos, irrigação manual, balanços (cálculo, consulta, reprocessamento), recomendações e `/calculate`.
- **ArchUnit:** domínio e aplicação sem `org.springframework.security`; apresentação não depende da infraestrutura (regra existente).
- **Testes existentes:** helper de teste (login por API ou `@WithMockUser` com `ownerId`) para autenticar as chamadas, sem alterar valores esperados. Os testes de controller (`@WebMvcTest`) importam a configuração de segurança ou usam usuário simulado.
- **Verificação final:** `clean test integrationTest jacocoTestCoverageVerification`, comparando com a linha de base de 991 testes unitários, 297 de integração e 88,97% de cobertura.

## Documentação

- ADR-010: autenticação por sessão, CSRF por cabeçalho com token em sessão, topologia cross-domain, sessão em memória e limitação em memória.
- README: variáveis de ambiente, bootstrap, redefinição de senha do admin, CORS e `SameSite` por ambiente, rollback manual das migrações (sem undo, como nas anteriores).
- `.env.example` e `docker-compose.yml` com as novas variáveis (sem valor padrão para senha).
- `project-handoff.md` atualizado ao fim da spec.

## Decisões fechadas na Fase 0 (27/12/2026)

- **Topologia:** hoje tudo é local (API em Docker em `localhost:8080`, frontend em Vite em `localhost:5173`). São o mesmo site, então `SameSite=Lax`, HTTP e cookie sem `Secure` no perfil `dev`.
- **Dados:** fictícios e locais. A V15 já nasce `NOT NULL`, sem adoção de órfãos.
- **Administrador:** o email vem de `AGROFLUXO_ADMIN_EMAIL`, definido pelo usuário no `.env` local (fora do versionamento). Não gravar email nem senha no repositório.
- **Limitador:** 5 falhas por par e 20 por IP em 15 minutos, bloqueio de 15 minutos.
- **Telefone:** só números brasileiros.
- **Aprovação sem email:** o administrador avisa o solicitante por fora do sistema, sem consulta de status.
- **Proxy reverso:** adiado para a implantação. `app.security.trusted-proxy` fica `false` por padrão.

## Pendências

- **Redefinição da senha do administrador:** por variável de uma execução (`AGROFLUXO_ADMIN_PASSWORD_RESET`), sem troca de senha para usuários comuns nesta etapa. Confirmada pelo usuário em 27/12/2026.
- **Contrato HTTP:** revisado em 27/12/2026 (seção Contrato HTTP), aprovado pelo usuário em 27/12/2026.

## Pendências

1. **Na implantação:** domínios e HTTPS por ambiente (definem `SameSite`, CORS e o risco de cookies de terceiros) e endereço do proxy confiável para `X-Forwarded-*`.
