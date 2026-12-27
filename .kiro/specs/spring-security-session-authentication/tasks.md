# Implementation Plan

Trabalho por fases. Ao fim de cada fase: compilar, rodar os testes, relatar o feito, as decisões e as pendências, e aguardar a aprovação do usuário antes da fase seguinte. Linha de base: 991 testes unitários, 297 de integração e 88,97% de cobertura de linha (25/12/2026). A V14 (contas) e a V15 (telefone e sexo opcionais, só para o administrador) já existem; a próxima migração livre é a V16.

## Tasks

- [x] 0. Checkpoint de decisões (sem código)
  - [x] 0.1 Pendências respondidas em 27/12/2026 (ver `design.md`, Decisões fechadas). Redefinição da senha do administrador confirmada.
  - [x] 0.2 Rotas, DTOs e uso do token CSRF revisados em 27/12/2026 (`design.md`, Contrato HTTP). Falta a aprovação do usuário.
  - [x] 0.3 Registrar as decisões fechadas no `design.md` (feito em 27/12/2026).
  - [x] 0.4 Fase 0 aprovada pelo usuário em 27/12/2026. A Fase 1 só começa por pedido explícito.
  - _Requirements: 1, 2, 4, 6_

- [x] 1. Modelar contas e solicitações
  - [x] 1.1 Criar o modelo de conta (status `PENDING`, `APPROVED`, `REJECTED`, papéis) com invariantes e validação, sem dependência de Spring (ArchUnit).
  - [x] 1.2 Criar a migração V14 (`accounts`, papéis, índice único de `username` e índice parcial de `email`) e os repositórios (porta e adaptador JPA).
  - [x] 1.3 Implementar a normalização de email e telefone e a geração do nome de usuário (acentos, conectores, nome de uma só palavra rejeitado, nome reservado `agrofluxo_adm`, menor sufixo livre a partir de 2, nova tentativa em corrida).
  - [x] 1.4 Testar regras de domínio (jqwik para o gerador), repositório e migração, incluindo unicidade e solicitação duplicada.
  - _Requirements: 2.1 a 2.5, 2.9, 7.2_

- [x] 2. Provisionar o primeiro administrador
  - [x] 2.1 Criar o `AdminBootstrap` (variáveis `AGROFLUXO_ADMIN_EMAIL` e `AGROFLUXO_ADMIN_PASSWORD`, sem valor padrão, falha clara se faltarem).
  - [x] 2.2 Implementar a redefinição explícita `AGROFLUXO_ADMIN_PASSWORD_RESET` e o log sem a senha.
  - [x] 2.3 Testar bootstrap repetido (idempotente, sem sobrescrever conta existente), falta de variável e senha inválida.
  - _Requirements: 2.10, 6.1 a 6.4_

- [x] 3. Implementar Spring Security, sessão e proteção das APIs
  - [x] 3.1 Adicionar as dependências (`spring-boot-starter-security`, `spring-security-test`) e a `SecurityFilterChain` com `denyAll` por padrão e as liberações explícitas (login, solicitação, CSRF, health, Actuator health, OpenAPI só em `dev`). Esta tarefa já protege todas as APIs de negócio.
  - [x] 3.2 Configurar `UserDetailsService`, `PasswordEncoder` adaptativo, login JSON com `changeSessionId`, resposta uniforme e comparação de hash fictícia.
  - [x] 3.3 Configurar timeout de 30 minutos, cookie (`HttpOnly`, `Secure`, `SameSite` por propriedade), logout 204 e consulta da sessão atual.
  - [x] 3.4 Configurar CSRF com token na sessão e entrega por `GET /auth/csrf` e pelo login, e CORS com origens explícitas, recusando `*`.
  - [x] 3.5 Configurar HTTPS e HSTS fora do `dev`, cabeçalhos de segurança, `forward-headers-strategy`, 401 e 403 e erro de CSRF no envelope Problem Details, e `show-details` do Actuator.
  - [x] 3.6 Implementar o limitador de tentativas configurável (par identificador + IP e IP), resposta 429 com `Retry-After`.
  - [x] 3.7 Criar a porta `CurrentUser` e sua implementação, e a regra de ArchUnit para `org.springframework.security`.
  - [x] 3.8 Adaptar os testes unitários e de integração existentes ao contexto autenticado (helper de login e CSRF), sem alterar valores esperados.
  - [x] 3.9 Cobrir login válido e inválido, timeout, logout, CSRF, CORS, 401, 403, 429 e a ausência de dados sensíveis nas respostas e nos logs.
  - _Requirements: 1, 3.1, 4, 5, 7.1 a 7.4_

- [x] 4. Criar as APIs de conta e administração
  - [x] 4.1 Implementar `POST /auth/access-requests` (202 uniforme, validação por campo, senha em hash).
  - [x] 4.2 Implementar listagem, aprovação e rejeição para `ROLE_ADMIN` (422 se não estiver pendente, descarte do hash na rejeição).
  - [x] 4.3 Documentar os contratos no OpenAPI e testar a integração HTTP, incluindo que pendente e rejeitada não autenticam.
  - _Requirements: 2, 5.2, 5.3_

- [x] 5. Isolar dados por usuário
  - [x] 5.1 Criar a migração V16 (`owner_id` `NOT NULL` em `areas`, `crops` e `soil_profiles`, FK e índices; o README avisa que bancos locais com dados fictícios precisam ser recriados) e propagar o proprietário nos agregados, repositórios e serviços, sem aceitar proprietário do payload. Conferir no código como o plano trata hoje ID de cultura ou perfil inexistente.
  - [x] 5.2 Aplicar filtro de proprietário em consultas, alterações e exclusões; recursos alheios respondem 404. Validar área, cultura e perfil do plano de manejo, `/calculate`, cálculo e reprocessamento de balanço e recomendações.
  - [x] 5.3 Cobrir com testes de integração dois usuários tentando listar, ler, criar, atualizar e excluir dados um do outro em todas as famílias de recurso: áreas, culturas, perfis de solo, planos de manejo, dados climáticos, irrigação manual, balanços, recomendações e `/calculate`.
  - [x] 5.4 Conferir que as mensagens de integridade e os 404 não vazam dados de terceiros.
  - _Requirements: 3.2 a 3.7_

- [x] 6. Documentação e implantação
  - [x] 6.1 Escrever o ADR-010 e atualizar `docs/adr/README.md`.
  - [x] 6.2 Atualizar README (variáveis, bootstrap, redefinição de senha, CORS e `SameSite` por ambiente, rollback manual das migrações), `.env.example` e `docker-compose.yml`.
  - [x] 6.3 Verificar `docker compose up --build` com as variáveis novas.
  - _Requirements: 4.3, 4.4, 6.6_

- [ ] 7. Verificação final
  - [x] 7.1 Executar `clean test integrationTest jacocoTestCoverageVerification`, registrar as contagens e a cobertura, e compará-las com a linha de base.
  - [x] 7.2 Conferir migrações, OpenAPI, logs sem dados sensíveis e os cenários de origem cross-domain nos ambientes definidos.
  - [x] 7.3 Atualizar o `project-handoff.md`. A spec só é encerrada com a aprovação do usuário.
