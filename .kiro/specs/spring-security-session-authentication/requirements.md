# Requirements Document

## Introduction

Esta spec adiciona autenticação e autorização ao backend Agrofluxo usando Spring Security e sessão HTTP. O acesso exige login em todas as APIs de negócio. A sessão expira após 30 minutos de inatividade e não há opção de permanência. Novas pessoas submetem uma solicitação de acesso, que fica pendente até a aprovação de um administrador. Cada usuário acessa apenas os próprios dados e manejos.

Decisões de escopo fechadas em 26/12/2026 e 27/12/2026 (a aprovação final ocorre na Fase 0 do `tasks.md`):

- Hoje frontend (Vite, `localhost:5173`) e API (Docker, `localhost:8080`) rodam só localmente. Em produção, ficarão em **domínios diferentes**, ainda não definidos; a configuração de domínios, `SameSite` e proxy fica por propriedade e a definição dos valores de produção é adiada para a implantação.
- Frontend e API em domínios diferentes Isso exige CORS com credenciais, cookie `SameSite` conforme a relação entre os domínios (ver Requisito 4) e entrega do token CSRF no corpo da resposta, porque o JavaScript do frontend não lê cookies do domínio da API.
- Existem dois papéis: `ROLE_USER` e `ROLE_ADMIN`. O administrador só aprova ou rejeita solicitações. O papel não dá acesso a dados de outros usuários.
- A senha é definida pelo próprio usuário na solicitação de acesso, guardada apenas como hash e ativada na aprovação. Não há envio de email nesta etapa.
- A sessão fica em memória, com uma única instância da aplicação.
- O solicitante é avisado da aprovação pelo administrador, fora do sistema (por exemplo, pelo telefone informado). Não há consulta de status nem envio de email.
- Os dados existentes são fictícios e locais. Não há adoção de registros antigos: quem tiver dados locais recria o banco antes de aplicar a migração (`docker compose down -v`).
- Fora do escopo: MFA, confirmação de email, login social, recuperação ou troca de senha, compartilhamento de dados entre usuários e tela de administração.

## Requirements

### Requirement 1: Autenticação e sessão

**User Story:** Como usuário aprovado, quero autenticar com email ou nome de usuário e senha, para acessar o Agrofluxo.

#### Acceptance Criteria

1. QUANDO credenciais válidas de uma conta aprovada forem apresentadas, o backend DEVERÁ autenticar a conta e criar sessão Spring Security, regenerando o identificador da sessão (proteção contra fixação de sessão).
2. O identificador de autenticação DEVERÁ aceitar email ou nome de usuário, sem diferenciar maiúsculas de minúsculas e ignorando espaços nas pontas. O login DEVERÁ ser feito por requisição JSON, sem redirecionamento, e a resposta DEVERÁ trazer os dados mínimos do usuário (nome de usuário, nome, papel) e o token CSRF (Requisito 4.5).
3. A sessão DEVERÁ expirar após 30 minutos de inatividade e NÃO DEVERÁ possuir opção de "manter conectado".
4. O identificador de sessão DEVERÁ ser entregue por cookie com `HttpOnly`, `Secure` em produção HTTPS e `SameSite` conforme o Requisito 4.3.
5. Senhas persistidas DEVERÃO usar `PasswordEncoder` adaptativo do Spring Security (`DelegatingPasswordEncoder`, com BCrypt por padrão). Senha em texto puro não poderá ser armazenada, registrada em logs ou devolvida em respostas.
6. QUANDO o login falhar, a API DEVERÁ responder 401 com mensagem genérica e idêntica para conta inexistente, senha incorreta, solicitação pendente, solicitação rejeitada e conta bloqueada por tentativas, sem revelar a existência do email ou nome de usuário. O tempo de resposta NÃO DEVERÁ distinguir conta inexistente de senha incorreta (comparação de hash também para identificador inexistente).
7. DEVERÁ existir uma consulta da sessão atual, que devolve os dados mínimos do usuário autenticado e 401 sem sessão válida.

### Requirement 2: Solicitação e aprovação de acesso

**User Story:** Como visitante, quero solicitar acesso, para que o administrador avalie meu cadastro.

#### Acceptance Criteria

1. O endpoint público de solicitação DEVERÁ receber nome completo, email, sexo, telefone e senha.
2. O sexo DEVERÁ aceitar exclusivamente os valores `Masculino` ou `Feminino`.
3. O backend DEVERÁ validar os campos obrigatórios e rejeitar dados inválidos com 400 e erros por campo (`violations[]`, como no restante da API):
   - nome completo com pelo menos duas palavras (nome e sobrenome);
   - email em formato válido, normalizado (espaços removidos e minúsculas) antes de gravar;
   - telefone brasileiro com DDD (10 ou 11 dígitos, aceitando máscara e prefixo `+55`), gravado só com dígitos;
   - senha com 8 a 72 bytes em UTF-8 (limite do BCrypt), sem outras regras de composição;
   - limite de tamanho para cada campo, compatível com as colunas.
4. O backend DEVERÁ gerar o nome de usuário a partir do primeiro nome e do último sobrenome, em minúsculas, sem acentos, separados por ponto. Preposições e conectores finais (`da`, `de`, `do`, `das`, `dos`, `e`) NÃO contam como sobrenome, e caracteres fora de `a-z` e `0-9` são removidos de cada parte. Para "Luiz Paulo da Silva Campos", o resultado-base é `luiz.campos`.
5. SE o nome gerado já estiver em uso (por conta pendente, aprovada ou rejeitada) ou for reservado (`agrofluxo_adm`), ENTÃO o backend DEVERÁ usar o menor sufixo numérico livre a partir de 2 (`luiz.campos2`, `luiz.campos3`), garantido pela restrição única do banco com nova tentativa em caso de corrida, sem sobrescrever outra conta.
6. Uma solicitação válida DEVERÁ ser gravada como `PENDING`, NÃO DEVERÁ criar sessão e NÃO DEVERÁ permitir acesso às APIs protegidas. A resposta (202) DEVERÁ ser a mesma para email novo e para email já cadastrado, sem criar conta duplicada nesse caso, para não permitir enumeração.
7. A aprovação e a rejeição DEVERÃO ser feitas por usuário com `ROLE_ADMIN`. Não há aprovação automática, e nenhuma solicitação pendente ou rejeitada poderá autenticar. A rejeição aceita um motivo opcional e descarta o hash da senha.
8. O administrador DEVERÁ poder listar solicitações por status (com paginação) e decidir sobre uma solicitação pendente. Decidir sobre uma solicitação que não está pendente DEVERÁ responder 422.
9. Um email com solicitação `REJECTED` PODERÁ ser usado em nova solicitação. A unicidade de email vale só entre solicitações `PENDING` e contas `APPROVED`.
10. O primeiro administrador DEVERÁ ser provisionado como `agrofluxo_adm` por procedimento de inicialização seguro e documentado (Requisito 6), sem senha padrão no código, repositório ou migração.

### Requirement 3: Autorização e isolamento de dados

**User Story:** Como usuário, quero acessar apenas os meus próprios dados e manejos, para manter a privacidade da operação.

#### Acceptance Criteria

1. Todas as APIs de negócio DEVERÃO exigir usuário autenticado com `ROLE_USER`. Somente estas operações poderão ser públicas: login, solicitação de acesso, obtenção do token CSRF, `GET /api/v1/health` e `/actuator/health`. A documentação OpenAPI (`/v3/api-docs`, `/swagger-ui.html`) DEVERÁ ficar pública só no perfil `dev` e desativada nos demais.
2. Toda consulta, criação, alteração e exclusão de dados de negócio DEVERÁ ser limitada ao usuário autenticado. O proprietário DEVERÁ vir sempre da sessão, nunca do payload.
3. Tentar acessar ou modificar recurso pertencente a outro usuário DEVERÁ responder exatamente como recurso inexistente (404), sem revelar dados nem a existência do recurso. Listagens e filtros DEVERÃO conter só dados do próprio usuário.
4. O vínculo de proprietário DEVERÁ existir em `areas`, `crops` e `soil_profiles`, que são entidades independentes entre si. Os demais recursos (planos de manejo, dados climáticos, irrigação manual, balanços hídricos e recomendações) DEVERÃO herdar o proprietário pela área, e os estágios de cultura pela cultura.
5. Criar ou atualizar um plano de manejo DEVERÁ exigir que a área, a cultura e o perfil de solo informados pertençam ao usuário autenticado. Um ID de recurso de outro usuário DEVERÁ ser tratado como inexistente. O cálculo de recomendação e o cálculo e reprocessamento de balanço também DEVERÃO validar o proprietário da área.
6. Mensagens de erro, incluindo as de violação de integridade (por exemplo, exclusão de área com recomendação), NÃO DEVERÃO revelar dados de outros usuários.
7. O escopo da primeira versão DEVERÁ ter um único perfil de usuário de negócio. O administrador (`ROLE_ADMIN`) não acessa dados de negócio de terceiros. A conta `agrofluxo_adm` PODERÁ ter dados próprios (ela também recebe `ROLE_USER`).

### Requirement 4: CSRF, CORS e implantação

**User Story:** Como responsável pelo sistema, quero que a sessão por cookie esteja protegida, para reduzir acesso indevido.

#### Acceptance Criteria

1. Métodos que alteram dados (POST, PUT, PATCH, DELETE), inclusive login e logout, DEVERÃO exigir token CSRF no cabeçalho `X-CSRF-TOKEN`. Requisição sem token ou com token inválido DEVERÁ responder 403 no envelope de erro. A solicitação pública de acesso e o login também exigem o token, obtido antes pelo endpoint público do item 5.
2. CORS DEVERÁ permitir somente origens explicitamente configuradas por ambiente (lista em configuração), com `allowCredentials=true`, métodos e cabeçalhos explícitos (incluindo `X-CSRF-TOKEN` e `Content-Type`). Origem curinga NÃO poderá ser usada com credenciais, e a aplicação DEVERÁ recusar iniciar com `*` configurado.
3. A configuração de `SameSite`, domínio do cookie e origens DEVERÁ vir de propriedades por ambiente:
   - Se frontend e API estiverem no mesmo site (mesmo domínio registrável, por exemplo `app.exemplo.com` e `api.exemplo.com`), usar `SameSite=Lax`. É a opção preferida.
   - Se estiverem em sites diferentes, usar `SameSite=None; Secure`. Nesse caso, navegadores que bloqueiam cookies de terceiros (Safari, Firefox em modo estrito, Chrome com bloqueio ativado) podem impedir a sessão. Isso é um risco aceito somente com decisão explícita do usuário na Fase 0.
4. A aplicação DEVERÁ exigir HTTPS em produção, aceitando o redirecionamento feito por proxy reverso (cabeçalhos `X-Forwarded-*` de proxy confiável) e enviando `Strict-Transport-Security`. Fora de produção (`dev`), HTTP e cookie sem `Secure` são permitidos.
5. O token CSRF DEVERÁ ser guardado na sessão e entregue no corpo da resposta de um endpoint público (`GET`) e do login, com o nome do cabeçalho, para o frontend em outro domínio enviá-lo. O cookie `XSRF-TOKEN` legível por JavaScript NÃO DEVERÁ ser usado.

### Requirement 5: Logout e respostas de segurança

**User Story:** Como usuário, quero encerrar a sessão, para impedir novos acessos com o navegador atual.

#### Acceptance Criteria

1. O endpoint de logout DEVERÁ invalidar a sessão no servidor e expirar o cookie correspondente, respondendo 204. Logout sem sessão ativa também responde 204.
2. Requests sem sessão válida em APIs protegidas DEVERÃO receber 401. Usuário autenticado sem o papel necessário (por exemplo, `ROLE_USER` em rota administrativa) DEVERÁ receber 403. Sessão expirada DEVERÁ receber 401, sem redirecionamento.
3. Respostas de erro de autenticação, autorização e CSRF DEVERÃO seguir o envelope de erro existente (Problem Details, `application/problem+json`), sem stack trace, senha, ID de sessão ou detalhes internos.
4. Tentativas repetidas de login com falha DEVERÃO ser limitadas, com parâmetros configuráveis (número de tentativas, janela e duração do bloqueio):
   - contagem por par identificador normalizado + IP, e outra contagem por IP, com limite maior;
   - o identificador contado inclui identificadores inexistentes, para a resposta não revelar a conta;
   - bloqueio responde 429, com a mesma mensagem genérica e `Retry-After`;
   - login com sucesso zera o contador do par;
   - valores iniciais propostos: 5 falhas por par e 20 por IP em 15 minutos, bloqueio de 15 minutos;
   - o estado fica em memória, e o IP vem do endereço remoto, ou de `X-Forwarded-For` somente quando o proxy for confiável (configuração).
5. A aplicação DEVERÁ enviar cabeçalhos de segurança padrão do Spring Security (`X-Content-Type-Options`, `Cache-Control: no-store` nas respostas autenticadas, `X-Frame-Options`).

### Requirement 6: Bootstrap do administrador

**User Story:** Como responsável pelo sistema, quero criar o primeiro administrador sem senha embutida no código, para poder aprovar as primeiras solicitações.

#### Acceptance Criteria

1. NA inicialização, SE não existir conta `agrofluxo_adm`, ENTÃO a aplicação DEVERÁ criá-la como `APPROVED`, com `ROLE_ADMIN` e `ROLE_USER`, usando a senha da variável de ambiente `AGROFLUXO_ADMIN_PASSWORD` e o email da variável `AGROFLUXO_ADMIN_EMAIL`, aplicando a mesma validação de senha do Requisito 2.3. A senha é codificada antes de gravar.
2. SE a conta não existir e alguma das variáveis faltar ou for inválida, ENTÃO a aplicação DEVERÁ falhar na inicialização com mensagem clara, sem registrar o valor da senha, de forma coerente com a decisão 13 do handoff (credenciais sem valor padrão).
3. SE a conta `agrofluxo_adm` já existir, ENTÃO a inicialização NÃO DEVERÁ alterar sua senha, email, status ou papéis, e as variáveis são ignoradas. A execução repetida DEVERÁ ser idempotente.
4. A redefinição da senha do administrador DEVERÁ exigir ação explícita e documentada: a variável `AGROFLUXO_ADMIN_PASSWORD_RESET=true` com a nova senha, usada em uma única inicialização. É a única exceção ao item 3 e deve constar em log (sem a senha) quando usada.
5. O procedimento DEVERÁ estar documentado no README, no `.env.example` e no `docker-compose.yml`, sem valor padrão para a senha.

### Requirement 7: Compatibilidade e qualidade

**User Story:** Como mantenedor, quero que a autenticação entre sem quebrar o que já existe, para manter o build confiável.

#### Acceptance Criteria

1. Os testes unitários e de integração existentes DEVERÃO ser adaptados para o novo contexto autenticado (autenticação e CSRF nas chamadas), mudando apenas a forma de chamar. Valores esperados NÃO DEVERÃO mudar.
2. As regras do ArchUnit DEVERÃO continuar válidas: domínio e aplicação não dependem de Spring Security; o usuário atual chega à aplicação por uma porta própria.
3. `/actuator/health` DEVERÁ deixar de expor detalhes (componentes, banco) a usuários anônimos, e continuar respondendo 503 quando o banco cair (decisão 10 do handoff).
4. Logs NÃO DEVERÃO conter senha, cookie, token CSRF, telefone nem email completo de solicitações.
5. A cobertura de linha medida pelo JaCoCo DEVERÁ continuar acima de 80% na tarefa `test`.
6. Nenhuma restrição de unicidade global de nome existe hoje em `areas`, `crops` ou `soil_profiles`; ela NÃO DEVERÁ ser criada.

## Glossary

- **Solicitação pendente**: cadastro submetido que ainda não foi aprovado por administrador e não pode autenticar.
- **Solicitação rejeitada**: cadastro recusado por administrador, sem hash de senha e sem acesso.
- **Nome de usuário**: identificador criado a partir do primeiro nome e último sobrenome, em minúsculas e separados por ponto, com sufixo numérico em caso de colisão.
- **Sessão**: contexto autenticado mantido pelo Spring Security, com 30 minutos de inatividade.
- **Proprietário do dado**: usuário autenticado a quem pertence uma área, cultura ou perfil de solo, e, por herança, os demais recursos.
- **Mesmo site**: frontend e API com o mesmo domínio registrável, mesmo com subdomínios e portas diferentes.

