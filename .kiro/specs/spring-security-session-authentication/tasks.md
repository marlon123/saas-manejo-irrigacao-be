# Implementation Plan

## Tasks

- [ ] 1. Fechar contratos e decisões de implantação
  - [ ] 1.1 Alinhar endpoints, DTOs e envelope de erro com o frontend.
  - [ ] 1.2 Definir origens/HTTPS, política de cookie, CSRF e CORS por ambiente.
  - [ ] 1.3 Definir aprovação, definição de senha, bootstrap do administrador e colisões do nome de usuário.

- [ ] 2. Modelar contas e solicitações
  - [ ] 2.1 Criar modelo de conta e status pendente/aprovado/rejeitado com invariantes e validação.
  - [ ] 2.2 Criar migração Flyway, índices únicos e repositórios para conta e solicitação.
  - [ ] 2.3 Implementar normalização de email e geração de username a partir do primeiro nome e último sobrenome, incluindo acentos, nomes incompletos e colisões conforme decisões fechadas.
  - [ ] 2.4 Testar regras de domínio e repositório, incluindo unicidade e solicitação duplicada.

- [ ] 3. Implementar Spring Security e sessão
  - [ ] 3.1 Adicionar dependências/configuração Spring Security compatíveis com Spring Boot 3.3.5.
  - [ ] 3.2 Configurar autenticação por email ou username com `PasswordEncoder` adaptativo.
  - [ ] 3.3 Configurar timeout de 30 minutos, fixação de sessão, cookie seguro, CSRF e logout.
  - [ ] 3.4 Configurar CORS por origens explicitamente permitidas, sem wildcard com credenciais.
  - [ ] 3.5 Cobrir autenticação válida/inválida, timeout, logout, CSRF, CORS e respostas de erro.

- [ ] 4. Criar APIs de conta
  - [ ] 4.1 Implementar login e consulta de sessão atual.
  - [ ] 4.2 Implementar solicitação pública com nome completo, email, sexo limitado a Masculino/Feminino e telefone.
  - [ ] 4.3 Implementar operação controlada de aprovação/rejeição e fluxo definido de configuração de senha.
  - [ ] 4.4 Implementar limitação configurável de tentativas sem enumeração de contas.
  - [ ] 4.5 Documentar contratos no OpenAPI e testar integração HTTP.

- [ ] 5. Isolar dados por usuário
  - [ ] 5.1 Associar áreas ao proprietário e propagar propriedade aos recursos relacionados sem confiar no payload.
  - [ ] 5.2 Aplicar filtros de proprietário em consultas e validar autorização em alterações e exclusões.
  - [ ] 5.3 Cobrir com testes de integração dois usuários tentando listar, ler, criar, atualizar e excluir dados um do outro em todas as famílias de recurso.
  - [ ] 5.4 Liberar somente endpoints públicos explicitamente definidos e manter todas as APIs de negócio autenticadas.

- [ ] 6. Provisionar primeiro administrador
  - [ ] 6.1 Criar procedimento seguro de bootstrap para `agrofluxo_adm` sem credenciais padrão versionadas.
  - [ ] 6.2 Documentar configuração de segredo, primeiro acesso e rotação/definição de senha.
  - [ ] 6.3 Testar bootstrap repetido e garantir que não sobrescreve uma conta existente.

- [ ] 7. Verificação final
  - [ ] 7.1 Executar `test`, `integrationTest` e `jacocoTestCoverageVerification`, registrar contagens e cobertura.
  - [ ] 7.2 Conferir migração, OpenAPI, logs sem dados sensíveis e cenários de origem cross-domain nos ambientes definidos.
