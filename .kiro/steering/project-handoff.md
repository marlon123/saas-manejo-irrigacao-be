---
inclusion: always
---

# Contexto do projeto (handoff entre sessões)

Este arquivo resume o estado do projeto ao fim da sessão de 27/12/2026 (a anterior foi 25/12/2026). Leia antes de agir. Ele complementa a spec em `.kiro/specs/irrigation-management-backend/` (requirements.md, design.md e tasks.md, todos em pt-br) e também as specs `.kiro/specs/irrigation-water-balance-module/`, `.kiro/specs/water-balance-tr-interval-rule/` `.kiro/specs/center-pivot-irrigation-timing/` e `.kiro/specs/water-balance-plan-chain-independence/` e `.kiro/specs/spring-security-session-authentication/`. Em caso de divergência sobre o estado das fases, o `tasks.md` é a referência.

## Regras de trabalho combinadas com o usuário

- **Idioma:** toda documentação nova em pt-br. Identificadores de código ficam em inglês.
- **Ritmo:** trabalhar por fases do `tasks.md`. Ao fim de cada fase, compilar, rodar os testes, informar o que foi feito, as decisões e as pendências, e aguardar aprovação antes da fase seguinte.
- **Fórmulas:** não inventar fórmulas agronômicas (Item em Aberto 1). O motor de cálculo não tem nenhuma metodologia registrada em produção. A `FakeCalculationMethod` dos testes devolve um resultado fixo e não é uma metodologia. O balanço hídrico (`WaterBalanceCalculator`, fora do motor) usa só as fórmulas fornecidas pelo usuário, metodologia `WATER_BALANCE_AFD`, versão vigente "5.0" (cadeia independente por plano). A "3.0" trouxe a regra por limiares de TR e DH e o `applied_depth` (V9); a "4.0" o tempo do pivô.
- **Decisões relevantes:** apresentar alternativas e justificar antes de decidir.
- **Status das fases:** não dar uma fase como concluída sem ter verificado build e testes de fato. Conferir os números nos relatórios (`build/test-results`, JaCoCo), não só o `BUILD SUCCESSFUL`.
- **Encerramento de spec:** a spec só é encerrada com a aprovação do usuário.
- **Renomeações:** nos testes de preservação, mudam só nomes, rotas e rótulos, nunca valores esperados.

## Ambiente

- **Local do projeto:** `C:\dev\saas-manejo-irrigacao`. É a cópia válida.
- **Cópia antiga:** `C:\Users\UserTQI\OneDrive - T Q I Tecnologia e Qualidade Em Informatica Ltda\Documentos\Projetos\saas-manejo-irrigacao` está DESATUALIZADA. Não editar lá. O OneDrive travava a pasta `build\` e fazia leituras de arquivo voltarem com conteúdo antigo.
- **JDK 21:** `C:\Program Files\Java\jdk-21.0.13.1` (o caminho antigo `jdk-21.0.13.0.3` não existe mais). O `java` não está no PATH do terminal do agente; definir `JAVA_HOME` antes de chamar o Gradle.
- **Gradle:** não há Gradle instalado. Usar o wrapper `gradlew.bat` (Gradle 8.10.2).
- **Docker:** Docker Desktop instalado (Engine 29.9.3). O Docker Desktop precisa estar aberto para a tarefa `integrationTest`; confirmar com `docker version` (a linha do servidor deve aparecer).
- **Terminal:** funcionando desde 11/11/2026. A causa dos travamentos anteriores era a política de execução `Restricted` do PowerShell 5.1, que impedia a integração do terminal do Kiro: a ferramenta devolvia o controle antes do fim (`Exit Code: -1`) e os comandos seguintes entravam em fila. Foi aplicado `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` (reverter com `Undefined`). Agora os comandos esperam o fim e devolvem o código real.
- **Como rodar o build:**
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.13.1"; $env:GRADLE_EXIT_CONSOLE = "1"; .\gradlew.bat <tarefas> --no-daemon --console=plain
  ```
  O `GRADLE_EXIT_CONSOLE` evita que um build com falha pare no `Press any key to exit`. Verificação completa: `clean test integrationTest jacocoTestCoverageVerification` (cerca de 4 minutos).
- **Processos Java órfãos:** processos de execuções anteriores podem travar `build\test-results`. Encerrar só o processo órfão e rodar de novo.
- **Docker no terminal do agente:** a ferramenta bloqueia `docker run -d`. Para isso, usar o processo gerenciado (`control_pwsh_process`) e sempre remover o contêiner num `finally`. No PowerShell 5.1, chamar a API com `curl.exe --noproxy '*' --max-time N`, porque o `Invoke-RestMethod` pode travar.

## Stack

- **Base:** Java 21, Spring Boot 3.3.5, Gradle Kotlin DSL, PostgreSQL (16 nos testes; a versão do ambiente será definida na Fase 8), Flyway, Spring Data JPA/Hibernate.
- **Bibliotecas:** Bean Validation, MapStruct 1.6.3 (só na apresentação), Springdoc 2.6.0 e logstash-logback-encoder 8.0.
- **Testes:** JUnit 5, Mockito, jqwik 1.9.0, ArchUnit 1.3.0, Testcontainers 1.21.4 e JaCoCo 0.8.12.
- **Testcontainers:** precisa ser 1.21.4 ou superior. A 1.20.x usa a API 1.32 do Docker, recusada pelo Engine 29+ (mínimo 1.44). A versão é fixada também pela propriedade `testcontainers.version`, porque o BOM do Spring Boot gerencia o core transitivo.
- **Tarefas Gradle:** `test` exclui `@Tag("integration")` e não precisa de Docker. `integrationTest` roda só os testes com essa tag. O JaCoCo mede apenas a tarefa `test`, com meta de 80% de linha aplicada em `check`.

## Estado das fases (tasks.md)

- **Fases 1 a 8 (irrigation-management-backend):** concluídas e marcadas no `tasks.md`. Todas as 8 fases do plano estão entregues.
- **irrigation-water-balance-module:** spec concluída.
- **water-balance-tr-interval-rule:** spec concluída (Fases 0 a 10 e checkpoint) e aprovada pelo usuário em 01/12/2026.
- **center-pivot-irrigation-timing:** spec concluída (Fases 1 a 8) e encerrada com a aprovação do usuário em 22/12/2026. PV-05, PV-06, PV-10, PV-11, PV-12 e PV-13 foram aprovados em 22/12/2026.
- **water-balance-plan-chain-independence:** Fases 1 a 6 concluídas (Fase 6 em 25/12/2026: taxa do aspersor opcional no pivô, V13) (cadeia independente por plano, versão "5.0"; plano ativo por flag `active`, um por área, `endDate` obrigatória, sobreposição permitida, V12; ADR-009). Spec encerrada com a aprovação do usuário em 25/12/2026.
- **spring-security-session-authentication:** Fases 0 a 7 concluídas e spec encerrada com a aprovação do usuário em 27/12/2026 (autenticação por sessão, aprovação manual de acesso, CSRF por cabeçalho, CORS, limitador de login, administrador inicial e isolamento de dados por usuário; ADR-010).
- **Migrações:** V1 a V16 (V16: `owner_id` `NOT NULL` em `areas`, `crops` e `soil_profiles`; V15: telefone e sexo opcionais em `accounts`; V14: `accounts` e `account_roles`; V13: taxa do aspersor anulável no pivô; V12: flag `active` e `end_date` obrigatória no plano; V9: `applied_depth`; V10: `irrigation_system` no plano; V11: colunas do pivô e `irrigation_system` no balanço).
- **Última verificação completa (27/12/2026, `clean test integrationTest jacocoTestCoverageVerification`, BUILD SUCCESSFUL):** 1.117 testes unitários (101 arquivos) e 378 de integração (51 arquivos), sem falhas, erros nem testes pulados. Cobertura de linha de 82,45% (3.297 de 3.999 linhas), medida só com os unitários (os testes de segurança e de isolamento são de integração, que o JaCoCo não soma). Depois dessa rodada entrou o `CrossSiteEnvironmentIntegrationTest` (3 testes de integração, cenário `SameSite=None` e CORS entre sites), rodado à parte e aprovado, o que leva os de integração a 381. Linha de base anterior (25/12/2026): 991 unitários, 297 de integração e 88,97% de cobertura.
- **Testes de integração** (`@Tag("integration")`, base `support/PostgresIntegrationTest` com container singleton e `@ServiceConnection`):
  - `MigrationIntegrationTest`: V1 a V3 em ordem, schema, constraint deferrable, JSONB e falha de migração (uma `V99__broken_migration.sql` em `src/test/resources/db/failing-migration`).
  - `RepositoryRoundTripIntegrationTest`: round-trip dos quatro agregados, inclusive JSONB e troca de estágios de cultura.
  - `ApiLifecycleIntegrationTest`: ciclo de vida HTTP das três entidades, 422 ao excluir área com recomendação e cálculo (201, 404 e 422).
  - `RecommendationFilterIntegrationTest`: filtros por área, período e ambos.
  - `HealthIntegrationTest` e `DatabaseDownHealthIntegrationTest`: banco no ar e banco derrubado durante o teste.
  - `StructuredLoggingIntegrationTest`: logs JSON da aplicação completa.
  - `AuditTimestampsIntegrationTest`: defaults em UTC e trigger de `updated_at` (V3).
  - Principais novas (módulo de balanço hídrico e regra do TR): `ManagementPlanTrMigrationIntegrationTest`, `ManualIrrigationRenameMigrationIntegrationTest`, `LegacyBalanceBeforeV8ApiIntegrationTest`, `WaterBalanceTrIntervalApiIntegrationTest`, `ManualIrrigationApiIntegrationTest`, `OpenApiTerminologyIntegrationTest`, `LastRecommendedDateIntegrationTest`, `WaterBalanceUpdateStatementsIntegrationTest` e `ManualIrrigationContractBugConditionIntegrationTest`.
- **Testes de integração de segurança e conta** (pacote `presentation.security`, base `support/SecurityIntegrationTest`, que cria contas reais e faz login de verdade com sessão e token CSRF): `AuthenticationFlowIntegrationTest`, `AuthorizationAndCsrfIntegrationTest`, `LoginThrottleIntegrationTest`, `SensitiveDataInLogsIntegrationTest`, `SessionCookieHttpIntegrationTest` (servidor real, atributos do cookie), `RequireHttpsIntegrationTest`, `OpenApiDisabledIntegrationTest`, `OpenApiSecurityContractIntegrationTest`, `AccessRequestApiIntegrationTest`, `DataIsolationIntegrationTest` (dois usuários em todas as famílias de recurso) e `CrossSiteEnvironmentIntegrationTest`. Mais `AdminBootstrapIntegrationTest` e `AccountPersistenceIntegrationTest`.
- **Como os testes existentes passam pela autenticação:** o `MockMvc` injetado nos testes que estendem `PostgresIntegrationTest` já vem autenticado como `TestUsers.USER` e com CSRF (`AuthenticatedMockMvcConfig`). A base grava as contas dos usuários simulados antes de cada teste e define `owner_id` padrão no banco de teste para os inserts por SQL; as classes que contam contas (`SecurityIntegrationTest`, bootstrap, persistência de contas) devolvem `false` em `seedTestAccounts()`. Os `@WebMvcTest` usam `@AutoConfigureMockMvc(addFilters = false)`. Testes que chamam serviços direto usam `FixedCurrentUserConfig` (não mexa no `SecurityContextHolder`: trocar a estratégia quebra os filtros dos contextos em cache). Os serviços recebem `TestUsers.currentUser()`.- **Fase 8 (Docker, README e ADRs):** `Dockerfile`, `.dockerignore`, `docker-compose.yml`, `.env.example`, `.gitattributes`, `README.md` e `docs/adr/` (ADR-001 a ADR-005). Verificada com `docker compose up --build`. Existe um `.env` local, criado na verificação com senha aleatória, fora do versionamento.

## Decisões tomadas

Todas já estão refletidas no `design.md` e no `tasks.md`.

1. **Migração V2:** adicionou as colunas de unidade em `soil_profiles` (Req 3.14) e tornou `uq_crop_stage_order` `DEFERRABLE INITIALLY DEFERRED`, porque o Hibernate insere os estágios novos antes de excluir os antigos.
2. **Migração V3:** `created_at`/`updated_at` de `areas`, `crops` e `soil_profiles` são mantidas só pelo banco. Defaults em `now() AT TIME ZONE 'UTC'` e trigger `BEFORE UPDATE` (`set_updated_at()`), que só atua quando a linha muda. As entidades JPA não mapeiam essas colunas e a API não as expõe. Limitação conhecida: alterar só os estágios de uma cultura não atualiza `crops.updated_at`.
3. **Mapeadores da persistência são manuais.** Os value objects são records validados e os agregados não têm setters. O MapStruct é usado só nos DTOs da apresentação, com `unmappedTargetPolicy = ERROR`. Cobertos por `PersistenceMappersTest` (unitário) e pelo round-trip de integração.
4. **JSONB tipado:** `CalculationInputJson` e `CalculationResultJson`, com `@JdbcTypeCode(SqlTypes.JSON)`.
5. **Paginação inválida retorna 400, sem ajuste automático** (Req 1.18 e 2.15).
6. **Rota de cálculo:** `POST /api/v1/recommendations/calculate`.
7. **DTOs:** um mesmo request serve para criar e atualizar (o PUT substitui o recurso). Interpretado como a separação entre request e response exigida pelo Req 6.2.
8. **Cálculo para área inexistente retorna 404.** Ordem das verificações: validação (400), área (404), parâmetros do motor (400), metodologia (422).
9. **Validação:** o `ViolationCollector` acumula todas as violações em uma `ValidationFailedException`, que vira 400 com `violations[]`. Os agregados expõem métodos estáticos `validateX` para cada erro sair no campo certo, por exemplo `stages[0].kc`.
10. **`GET /api/v1/health`** sempre responde 200, com `healthy`/`degraded` e `connected`/`disconnected`. Para sondas, `/actuator/health` responde 503 quando o banco cai.
11. **Logs e datas:** log em JSON por padrão e legível no perfil `dev`. O campo `exceptionType` traz o nome qualificado da classe. Datas em UTC, com um `Clock` injetável.
12. **Ordenação de áreas:** parâmetros `sortBy` (`name` ou `areaHectares`) e `direction` (`asc` ou `desc`).
13. **Credenciais sem valor padrão** (Req 11.6): só `SPRING_DATASOURCE_URL` tem padrão. Sem usuário e senha, a aplicação falha no Flyway com `password authentication failed for user "${SPRING_DATASOURCE_USERNAME}"`, e o compose recusa iniciar (`${VAR:?}`).
14. **Contêineres:** `bootJar` com nome fixo `irrigation-backend.jar` e JAR plain desligado. Runtime como usuário não-root `app`. Portas publicadas só em `127.0.0.1`, porque no Docker Desktop uma porta publicada em todas as interfaces abria um listener em `::1` que travava as chamadas a `localhost`. Healthcheck do banco com `pg_isready -h 127.0.0.1`.

### Módulo de balanço hídrico

15. **TR é parâmetro do plano:** `minIrrigationIntervalDays`, inteiro de 1 a 10, obrigatório. Planos antigos migraram com TR = 1.
16. **`cycleDay` derivado:** `data − início do plano + 1`. Reinicia na troca de plano, assim como o LA do dia anterior (zerado no `cycleDay = 1`). Desde a versão "5.0", a AFD também reinicia: o primeiro dia de qualquer plano parte de AFDi = CAD × F, sem vínculo com o plano anterior (antes da "5.0", a AFDi vinha da AFDf do dia anterior e o cálculo exigia balanços sem lacuna desde o início do primeiro plano da área). Enviá-lo no corpo de `/calculate` dá 400.
17. **DH (antiga I, Irrigação Ideal):** `AFDi − AFDf` no `cycleDay = 1` e `(CAD × F) − AFDf` a partir do `cycleDay = 2`. F é decimal. Nos dias seguintes ao primeiro do plano, AFDi = AFDf do dia anterior do mesmo plano.
18. **Regra de recomendação (metodologia 3.0 em diante):** só TR e DH, com `>=` inclusivo: TR = 1 e DH >= 2; TR = 2 e DH >= 5; TR >= 3 e DH >= 3 × TR. Não há bloqueio de primeiro dia, regra de referência do intervalo nem "dias desde a referência" (removidos na V9). `noRecommendationReason` é sempre nulo; `FIRST_DAY_OF_FIRST_CYCLE` e `MIN_IRRIGATION_INTERVAL_NOT_REACHED` são valores legados, só lidos. A regra da versão "2.0" descrita antes neste item foi substituída.
19. **IM (antiga IR, Irrigação Real → Irrigação Manual):** entrada manual por área e data. Não entra em Op1; entra via LA (`LA = IM + DH` quando recomendado) e alimenta o Op3 do dia seguinte.
20. **Migrações V7 e V8 separadas:** V7 traz o TR no plano e as colunas `cycle_day`, `min_irrigation_interval_days`, `days_since_reference`, mais o índice parcial `idx_daily_water_balance_plan_recommended`. V8 é só RENAME: `applied_irrigation` → `manual_irrigation`, `applied_irrigation_mm` → `manual_irrigation_mm`, `irrigation_date` → `manual_irrigation_date`, `ideal_irrigation_mm` → `water_deficit_mm`. Vão no mesmo release do código (`ddl-auto: validate`). Sem undo; rollback manual descrito no README (ADR-007).
21. **Rota antiga removida:** `/applied-irrigation` responde 404, sem convivência. Rota nova: `/manual-irrigation`.
22. **Balanços gravados permanecem:** os da versão "1.0" são lidos com `cycleDay`, TR e `daysSinceReference` nulos. Só o reprocessamento aplica a regra nova (versão "2.0", ADR-006).
23. **`ForeignKeyViolationTranslator`** testa `manual_irrigation` ("irrigações manuais"). Nenhuma constraint de `daily_water_balance` pode conter esse trecho.
24. **Comentário "AFDf e I" na V6** fica como está (checksum do Flyway).

### Tempo de irrigação do pivô central (ADR-008)

25. **Tipo de sistema vem do plano do dia, não da área.** O plano tem `irrigationSystem` (`SPRINKLER` ou `CENTER_PIVOT`), enum `ManagementPlanIrrigationSystem`, coluna `management_plans.irrigation_system` (V10). `irrigationSystemType` da área é legado e obsoleto: nenhum código de cálculo o lê (revisado na Fase 6).
26. **Mudança de contrato do plano.** `POST /api/v1/areas/{areaId}/management-plans` e `PUT .../{planId}` exigem `irrigationSystem`; sem ele, 400 com `violations[]` e sem valor padrão (PV-12). Planos existentes viraram `SPRINKLER` pela V10.
27. **Novo comportamento do pivô.** Em dia recomendado de plano de pivô, a tabela fixa de 19 configurações (`PivotDepthTable`) define velocidade, lâmina e tempo de volta. Seleção por busca da primeira lâmina maior ou igual ao DH, com DH e lâminas arredondados a 1 casa (HALF_UP). Sem linha que cubra: `REIRRIGATION_REQUIRED` com a configuração máxima (10 %, 22,0 mm, 74,40 h). `operatingTime` é o tempo de volta. LA continua `IM + DH`. Com TR de 8 a 10, todo dia recomendado de pivô é `REIRRIGATION_REQUIRED`.
28. **API e histórico.** `results.pivotTiming` (nulo fora do pivô recomendado) e `inputs.irrigationSystem` (nulo nos balanços anteriores). Trocar o tipo do plano não recalcula balanços gravados (PV-09). Versão da metodologia "4.0" (V11 aditiva, sem backfill). Rollback manual de V10 e V11 no README.
29. **Rótulo da versão:** o pedido original e este handoff citavam "2.0", mas o código estava em "3.0" antes do pivô. Vale o código.
### Cadeia independente por plano e plano ativo por flag (ADR-009)

30. **Cadeia por plano (metodologia "5.0").** Primeiro dia de qualquer plano: AFDi = CAD × F, sem ler balanços anteriores. Demais dias: AFDf do dia anterior do mesmo plano. A lacuna é verificada só dentro do plano (`firstMissingDateForPlan`, por `plan_id`); balanço de outro plano no dia anterior conta como lacuna. `firstDayOfFirstPlan` virou `firstDayOfPlan` (coluna `first_day_of_first_plan` mantém o nome).
31. **Plano ativo por flag.** `active` e `endDate` obrigatórios no POST e no PUT (400 sem valor padrão). Só a flag define o ativo; sobreposição de períodos permitida; validação só `endDate >= startDate`. Um ativo por área: 422 sem desativação automática, mais índice `uq_management_plan_one_active_per_area` (`WHERE active`).
32. **Cálculo pelo plano ativo** com a data no período dele (422 sem plano ativo ou fora do período; o 400 anterior ao primeiro plano saiu). **Reprocessamento pelo `plan_id` gravado**, mesmo de plano inativo, com a mesma cadeia por plano.
33. **V12:** `end_date` em aberto recebeu o último dia com balanço corrente do plano (ou o `start_date`); todos os planos ficaram inativos e a ativação é manual. Rollback manual no README.
34. **Taxa do aspersor opcional no pivô (V13, Requisito 9).** Obrigatória só em `SPRINKLER` (POST e PUT); sistema ausente ou inválido continua exigindo a taxa. No pivô, aceita e gravada se enviada; sem taxa, o tempo vem só da tabela e o balanço grava a taxa nula. CHECKs `chk_management_plans_sprinkler_rate_required` e `chk_daily_water_balance_sprinkler_rate_required`.

### Autenticação, aprovação de acesso e isolamento por usuário (ADR-010)

35. **Sessão do Spring Security, sem JWT.** Cookie `AGROFLUXO_SESSION` (`HttpOnly`, `Secure`, `SameSite` por propriedade), 30 minutos de inatividade, sessão e limitador de tentativas em memória (uma instância). Login por JSON em `POST /api/v1/auth/login`, falha sempre igual (401 genérico, comparação de hash fictício). Bloqueio por tentativas é 429 com `Retry-After`: o requisito 1.6 cita 401 para conta bloqueada, mas o design e o 5.4 mandam 429, e vale o 429.
36. **CSRF por cabeçalho `X-CSRF-TOKEN`, com o token na sessão** (o frontend está em outro domínio e não lê cookies da API). O token vem de `GET /api/v1/auth/csrf` e do login, e muda no login. Login, logout e a solicitação pública de acesso também exigem o token. Em testes, `GET /auth/csrf` precede o login.
37. **Rotas.** Públicas: login, logout, `access-requests`, `GET /auth/csrf`, `GET /api/v1/health`, `GET /actuator/health` (e a OpenAPI só com `springdoc.api-docs.enabled=true`, perfil `dev`). `/api/v1/admin/**` exige `ROLE_ADMIN`, o resto de `/api/v1/**` exige `ROLE_USER`, e o final é `denyAll`. `/actuator/health` mostra componentes só ao administrador (`show-details: when-authorized`, `roles: ADMIN`) e segue 503 com o banco fora.
38. **Contas.** Solicitação pública vira `PENDING` (202 igual para email novo e já cadastrado, sem devolver o nome de usuário). Nome de usuário `primeiro.ultimo`, sem acentos, com o menor sufixo livre a partir de 2, único mesmo entre rejeitadas. Email único só entre pendentes e aprovadas. Aprovação e rejeição só por `ROLE_ADMIN`; a rejeição descarta o hash; decidir uma não pendente é 422. Sem email: o administrador avisa a pessoa por fora, usando o telefone da lista.
39. **Primeiro administrador** `agrofluxo_adm`, criado na subida com `AGROFLUXO_ADMIN_EMAIL` e `AGROFLUXO_ADMIN_PASSWORD` (sem valor padrão; falta ou valor inválido impede a subida). Conta existente não muda. `AGROFLUXO_ADMIN_PASSWORD_RESET=true` redefine só a senha, uma vez, com aviso no log. O administrador não tem telefone nem sexo (V15). O compose recusa iniciar sem as duas variáveis, e o compose ativa o perfil `dev`.
40. **Dados por proprietário (V16).** `owner_id` `NOT NULL` com chave estrangeira em `areas`, `crops` e `soil_profiles`; os demais herdam pela área, e os estágios pela cultura. A V16 usa `ADD COLUMN IF NOT EXISTS` mais `SET NOT NULL` e **falha com linhas existentes** (dados locais fictícios: recrie o banco com `docker compose down -v`). O proprietário vem sempre de `CurrentUser` (porta na aplicação; implementação em `infrastructure.security`). Os repositórios de área, cultura, perfil de solo e recomendação só têm métodos com o proprietário. Recurso alheio é 404, igual ao inexistente. O administrador não vê dados de negócio de terceiros.
41. **ArchUnit.** Domínio e aplicação não dependem de `org.springframework.security`. A senha é codificada pela porta `PasswordHasher` (`DelegatingPasswordEncoder`, BCrypt). A cadeia de segurança e os controllers de autenticação ficam em `presentation`; `UserDetailsService`, `CurrentUser` e o provedor, em `infrastructure.security`; limitador e propriedades (`SecurityProperties`), em `application.auth`.
42. **Ambientes.** Local: tudo em `localhost` (`dev`), `SameSite=Lax`, HTTP, cookie sem `Secure`, CORS para `http://localhost:5173`. `AGROFLUXO_FORWARD_HEADERS_STRATEGY` padrão `none` (com `framework` qualquer cliente forjaria `X-Forwarded-*`); `app.security.trusted-proxy` padrão `false`. Fora do `dev`, HTTPS obrigatório e HSTS.
43. **OpenAPI e Swagger UI.** O esquema de segurança tem dois itens: sessionCookie (cookie) e csrfHeader (cabeçalho X-CSRF-TOKEN). Operações protegidas herdam os dois e ganham 401 e 403. login, logout e ccess-requests declaram só csrfHeader (@SecurityRequirement(name = "csrfHeader")), e GET /auth/csrf não declara nada (@SecurityRequirements vazio). Se uma operação que exige CSRF for marcada sem segurança, o Swagger UI não envia o cabeçalho informado em Authorize e o login dá 403 (erro corrigido em 27/12/2026). Passo a passo no README, em Usar o Swagger UI.
44. **Código estável nas respostas de segurança (28/12/2026).** O Problem Details de 401, 403 e 429 ganhou a propriedade code (presentation.security.ProblemCodes): INVALID_CREDENTIALS e UNAUTHENTICATED (401), CSRF_INVALID e ACCESS_DENIED (403), TOO_MANY_LOGIN_ATTEMPTS (429). O frontend distingue os casos pelo code, não pelo texto de detail. Tabela no README. Pendência de produto: o backend não tem troca nem redefinição de senha de usuário comum feita pelo administrador (só a do administrador inicial, por variável de ambiente), então o Esqueci minha senha do frontend só orienta a procurar o administrador.
## Pendências
- **Implantação (ADR-010):** domínios e HTTPS por ambiente (definem `SameSite`, CORS e o risco de cookies de terceiros) e o endereço do proxy confiável para `X-Forwarded-*`. O cenário entre sites (`SameSite=None`) está coberto por teste, mas depende do bloqueio de cookies de terceiros dos navegadores.
- **Sessão e limitador em memória:** com mais de uma instância, trocar por Spring Session JDBC e limitador compartilhado.
- **Solicitação pública de acesso sem limite próprio:** o limitador cobre só o login. Acrescentar um limite por IP se houver abuso.
- **Visitantes anônimos criam sessão** em `GET /auth/csrf`: monitorar o consumo de memória.
- **`.env` local:** precisa de `AGROFLUXO_ADMIN_EMAIL` e `AGROFLUXO_ADMIN_PASSWORD` para o compose iniciar.

- **Validação explícita das credenciais na inicialização:** é opcional (ver design.md, Containerização). Hoje a falha acontece, mas com uma mensagem indireta.
- **Pasta antiga do OneDrive:** o usuário decide se apaga. Os arquivos temporários dela já foram removidos.
- **Itens em aberto da spec:** os 11 itens em aberto do requirements.md continuam sem confirmação do usuário (unidades, fontes de ETo e precipitação etc.). Foram adotados os padrões propostos.
- **Cobertura de integração:** o JaCoCo não soma os testes de integração. Se for desejado, criar um relatório combinado informativo, fora da regra do `check`, para o build continuar funcionando sem Docker.
- **Commit das Fases 3 a 10 da spec water-balance-tr-interval-rule:** o usuário faz manualmente.
- **Padrões do pivô (aprovados pelo usuário em 22/12/2026, mantidos aqui como registro):** PV-05 (nomes e tipos dos campos novos), PV-06 (versão "4.0"), PV-10 (sem endpoint da tabela), PV-11 (significado dos valores: lâmina bruta, velocidade como percentímetro, tempo de uma volta completa), PV-12 (400 sem valor padrão no plano) e PV-13 (nomes do enum, campo, coluna e migração).
