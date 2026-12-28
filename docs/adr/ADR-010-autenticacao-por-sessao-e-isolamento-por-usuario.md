# ADR-010: Autenticação por sessão, aprovação manual de acesso e isolamento de dados por usuário

- **Status:** Aceito
- **Data:** 27/12/2026

## Contexto

Até aqui a API era aberta: qualquer cliente lia e alterava qualquer dado. O sistema vai atender vários produtores, cada um com as próprias áreas, culturas e perfis de solo, e o frontend (Vite, `http://localhost:5173`) roda em outra origem que a API (`http://localhost:8080`). A spec é `spring-security-session-authentication`. Restrições combinadas com o usuário na Fase 0: sem envio de email, cadastro aprovado por um administrador, dados atuais fictícios e só locais, uma única instância da aplicação e proxy reverso só na implantação.

## Decisão

- **Sessão do Spring Security, sem token JWT.** O login é uma requisição JSON (`POST /api/v1/auth/login`) tratada por controller próprio: autentica com o `AuthenticationManager`, grava o `SecurityContext` na sessão e renova o identificador (`changeSessionId`). Não há `formLogin` nem `httpBasic` (o navegador não abre diálogo de senha em 401). O identificador é o email ou o nome de usuário, sem diferenciar maiúsculas. Toda falha (conta inexistente, senha errada, pendente, rejeitada) responde o mesmo 401 genérico, e o `DaoAuthenticationProvider` compara um hash fictício para o tempo de resposta não revelar a conta.
- **Cookie `AGROFLUXO_SESSION`.** `HttpOnly`, `Secure` e `SameSite` por propriedade (`server.servlet.session.cookie.*`). Sessão de 30 minutos de inatividade, sem "manter conectado". Topologia local: mesmo site, então `SameSite=Lax`, e só o perfil `dev` desliga o `Secure`. Em sites diferentes seria `SameSite=None; Secure`, sujeito ao bloqueio de cookies de terceiros dos navegadores; isso só vale com decisão explícita.
- **CSRF por cabeçalho, com o token na sessão.** O JavaScript do frontend não lê cookies do domínio da API, então o padrão `XSRF-TOKEN` não serve. Usa-se `HttpSessionCsrfTokenRepository` com o cabeçalho `X-CSRF-TOKEN`. O token vem de `GET /api/v1/auth/csrf` e da resposta do login (o login o renova), e o frontend o guarda em memória. Login, logout e a solicitação pública de acesso também exigem o token. O `GET /auth/csrf` cria sessão para visitantes anônimos, e o consumo de memória disso é aceito nesta etapa (instância única).
- **CORS com origens explícitas.** Lista em `app.security.cors.allowed-origins`, `allowCredentials=true`, métodos e cabeçalhos explícitos. A aplicação recusa iniciar com curinga.
- **HTTPS fora do `dev`.** `requiresSecure()` e `Strict-Transport-Security` quando `app.security.require-https=true` (o padrão). Atrás de proxy confiável, `server.forward-headers-strategy=framework`; o padrão é `none`, porque com `framework` qualquer cliente poderia forjar `X-Forwarded-*`. O limitador de tentativas só lê `X-Forwarded-For` com `app.security.trusted-proxy=true`.
- **Autorização negada por padrão.** A `SecurityFilterChain` termina em `denyAll`. Públicas: login, logout, solicitação de acesso, `GET /auth/csrf`, `GET /api/v1/health` e `GET /actuator/health`. A OpenAPI só fica pública com `springdoc.api-docs.enabled=true` (perfil `dev`). `/api/v1/admin/**` exige `ROLE_ADMIN`, e o resto de `/api/v1/**` exige `ROLE_USER`. Erros 401, 403 e de CSRF saem em Problem Details, com a propriedade estável `code` (`INVALID_CREDENTIALS`, `UNAUTHENTICATED`, `CSRF_INVALID`, `ACCESS_DENIED` e `TOO_MANY_LOGIN_ATTEMPTS`), para o frontend não depender do texto. O `/actuator/health` mostra os componentes só ao administrador, e continua 503 quando o banco cai.
- **Limitador de tentativas em memória.** Por par identificador normalizado + IP e por IP (5 e 20 falhas em 15 minutos, bloqueio de 15 minutos, configuráveis). Responde 429 com `Retry-After`. O login com sucesso zera o contador do par. Identificadores inexistentes contam, para a resposta não revelar a conta.
- **Cadastro com aprovação manual.** A solicitação pública (`POST /api/v1/auth/access-requests`) grava a conta como `PENDING` e responde 202, igual para email novo e já cadastrado. O nome de usuário é gerado como `primeiro.ultimo`, sem acentos, com o menor sufixo livre a partir de 2, garantido pela restrição única do banco (`accounts.username`, que também vale para contas rejeitadas, para nunca reutilizar um nome). O email é único só entre solicitações pendentes e contas aprovadas (índice parcial). O administrador lista, aprova ou rejeita; a rejeição descarta o hash da senha. Sem email, o administrador avisa a pessoa por fora, usando o telefone da lista.
- **Primeiro administrador por inicialização.** `agrofluxo_adm` é criado na subida, com `AGROFLUXO_ADMIN_EMAIL` e `AGROFLUXO_ADMIN_PASSWORD` (sem valor padrão; falta ou valor inválido impede a subida, com mensagem sem a senha). Conta existente não é alterada. A única exceção é `AGROFLUXO_ADMIN_PASSWORD_RESET=true`, que troca só a senha e registra um aviso no log. Telefone e sexo do administrador são opcionais (V15).
- **Dados isolados por proprietário.** `areas`, `crops` e `soil_profiles` ganham `owner_id` (V16). Os demais recursos herdam o proprietário pela área, e os estágios pela cultura. O proprietário vem sempre da sessão, pela porta `CurrentUser` (interface na aplicação, implementação sobre o `SecurityContextHolder` na infraestrutura). Os repositórios só têm métodos que recebem o proprietário, então um uso sem filtro não compila. Recurso de outro usuário responde 404, igual ao inexistente, em consultas, alterações, exclusões, no plano de manejo (área, cultura e solo), no cálculo de recomendação e no cálculo e reprocessamento de balanço. O administrador não acessa dados de negócio de terceiros.
- **Arquitetura.** Domínio e aplicação não dependem de `org.springframework.security` (regra de ArchUnit). A senha é codificada pela porta `PasswordHasher`, implementada com `DelegatingPasswordEncoder` (BCrypt).

## Alternativas consideradas

- **JWT.** Rejeitada: exigiria guardar o token no navegador (acessível ao JavaScript) ou montar renovação e revogação. A sessão no servidor se invalida na hora, no logout e na expiração.
- **Cookie `XSRF-TOKEN` legível por JavaScript.** Rejeitada: o frontend está em outro domínio e não o lê.
- **Spring Session JDBC.** Adiada: não há mais de uma instância. Quando houver, trocar o repositório de sessões e mover o limitador para o banco.
- **Aprovação automática.** Rejeitada pelo usuário.
- **Responder 403 ao acessar dado de outro usuário.** Rejeitada: revelaria que o recurso existe.
- **Row Level Security no PostgreSQL.** Rejeitada: o filtro na aplicação, com repositórios sem método sem dono e testes de isolamento por família de recurso, é mais simples de testar e depurar.
- **Adotar linhas antigas na V16 (V16 com `owner_id` nulo e V17 para torná-lo obrigatório).** Rejeitada: os dados são fictícios e locais, e a V16 já nasce `NOT NULL`.
- **Papéis só `ADMIN` e `USER` por tabela de papéis própria com permissões.** Rejeitada por excesso: a primeira versão tem um único perfil de negócio.

## Consequências

- **Mudança de contrato para o frontend.** Todas as rotas de negócio exigem sessão (401 sem ela). Requisições `POST`, `PUT`, `PATCH` e `DELETE` exigem `X-CSRF-TOKEN`, e todas as chamadas usam credenciais (`credentials: 'include'`). Fluxo: `GET /auth/me`, depois `GET /auth/csrf` e `POST /auth/login`, guardando o token novo da resposta. Em 403 por CSRF, buscar o token de novo e repetir uma vez. As rotas e os payloads de negócio não mudam.
- **Sessão e limitador em memória.** Perdem-se ao reiniciar e não valem para várias instâncias. Passar a rodar com mais de uma instância exige Spring Session JDBC e um limitador compartilhado.
- **Visitantes anônimos criam sessão** em `GET /auth/csrf`. O risco de consumo de memória é aceito nesta etapa e deve ser monitorado.
- **A V16 falha se o banco local já tiver áreas, culturas ou perfis de solo.** Recriar o banco (`docker compose down -v`) antes de subir. Rollback manual das V14 a V16 no README.
- **A solicitação pública de acesso não tem limite de tentativas próprio.** O limitador cobre só o login. Se houver abuso, acrescentar um limite por IP nessa rota.
- **Pendências para a implantação:** domínios e HTTPS por ambiente (definem `SameSite`, CORS e o risco de cookies de terceiros) e o endereço do proxy confiável para `X-Forwarded-*`.
