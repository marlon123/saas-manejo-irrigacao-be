# Requirements Document

## Introduction

Esta spec adiciona autenticação e autorização ao backend Agrofluxo usando Spring Security e sessão HTTP. O acesso exige login em todas as APIs e telas protegidas. A sessão expira após 30 minutos e não há opção de permanência. Novas pessoas submetem solicitação de acesso, que fica pendente de aprovação administrativa. Para esta primeira etapa existe um único perfil de usuário; cada usuário acessa apenas seus próprios dados e manejos. A configuração cross-domain permanece dependente da topologia de implantação.

## Requirements

### Requirement 1: Autenticação e sessão

**User Story:** Como usuário aprovado, quero autenticar com email ou nome de usuário e senha, para acessar o Agrofluxo.

#### Acceptance Criteria

1. QUANDO credenciais válidas forem apresentadas, o backend DEVERÁ autenticar a conta e criar sessão Spring Security.
2. O identificador de autenticação DEVERÁ aceitar email ou nome de usuário, sem diferenciar publicamente conta inexistente de senha incorreta.
3. A sessão DEVERÁ expirar após 30 minutos de inatividade e NÃO DEVERÁ possuir opção de “manter conectado”.
4. O identificador de sessão DEVERÁ ser entregue por cookie com `HttpOnly`, `Secure` em produção HTTPS e política `SameSite` definida conforme a topologia aprovada.
5. Senhas persistidas DEVERÃO usar `PasswordEncoder` adaptativo do Spring Security; senha em texto puro não poderá ser armazenada nem registrada em logs.
6. QUANDO login falhar, a API DEVERÁ responder com erro apropriado e mensagem genérica, sem revelar existência do email/nome de usuário.

### Requirement 2: Solicitação e aprovação de acesso

**User Story:** Como visitante, quero solicitar acesso, para que o administrador avalie meu cadastro.

#### Acceptance Criteria

1. O endpoint público de solicitação DEVERÁ receber nome completo, email, sexo e telefone.
2. O sexo DEVERÁ aceitar exclusivamente `Masculino` ou `Feminino`.
3. O backend DEVERÁ validar os campos obrigatórios, formato de email e telefone, e rejeitar dados inválidos com erros por campo.
4. O backend DEVERÁ gerar nome de usuário usando primeiro nome e último sobrenome, normalizados em minúsculas e separados por ponto; para “Luiz Paulo da Silva Campos”, o resultado-base será `luiz.campos`.
5. SE o nome gerado já estiver em uso, ENTÃO o backend DEVERÁ gerar uma variante única de forma determinística e segura, sem sobrescrever outra conta.
6. Uma solicitação válida DEVERÁ ser registrada como pendente e NÃO DEVERÁ criar sessão nem permitir acesso às APIs protegidas.
7. A decisão de aprovação deverá ser feita por administrador; como não há aprovação automática, nenhuma solicitação pendente poderá autenticar.
8. O primeiro administrador deverá ser provisionado como `agrofluxo_adm` por procedimento de inicialização seguro documentado, sem senha padrão no código, repositório ou migração.

### Requirement 3: Autorização e isolamento de dados

**User Story:** Como usuário, quero acessar apenas os meus próprios dados e manejos, para manter a privacidade da operação.

#### Acceptance Criteria

1. Todas as APIs de negócio DEVERÃO exigir usuário autenticado; somente operações explicitamente públicas de autenticação, solicitação e saúde poderão ser liberadas.
2. Toda consulta, criação, alteração e exclusão de dados de negócio DEVERÁ ser limitada ao usuário autenticado.
3. Tentar acessar ou modificar recurso pertencente a outro usuário DEVERÁ falhar sem revelar dados do proprietário.
4. A associação do usuário deverá abranger áreas e dados dependentes, incluindo culturas/perfis relacionados, planos, lançamentos diários, balanços e recomendações, de acordo com as relações existentes.
5. O escopo da primeira versão DEVERÁ ter um único perfil de usuário; compartilhamento e perfil administrativo de uso geral ficam fora desta entrega, exceto a capacidade mínima de aprovar solicitações e provisionar a conta inicial.

### Requirement 4: CSRF, CORS e implantação

**User Story:** Como responsável pelo sistema, quero que a sessão por cookie esteja protegida, para reduzir acesso indevido.

#### Acceptance Criteria

1. Métodos que alteram dados DEVERÃO ter proteção CSRF compatível com autenticação por cookie.
2. CORS DEVERÁ permitir somente origens explicitamente configuradas; credenciais não poderão ser habilitadas para origem curinga.
3. A configuração de `SameSite`, domínios de cookie e origens deverá suportar a topologia de implantação aprovada, inclusive frontend/API em domínios diferentes quando necessário.
4. A aplicação DEVERÁ exigir HTTPS em produção para proteger credenciais e cookies.

### Requirement 5: Logout e respostas de segurança

**User Story:** Como usuário, quero encerrar a sessão, para impedir novos acessos com o navegador atual.

#### Acceptance Criteria

1. O endpoint de logout DEVERÁ invalidar a sessão no servidor e expirar o cookie correspondente.
2. Requests sem sessão válida em APIs protegidas DEVERÃO receber resposta de não autenticado; usuário autenticado sem autorização DEVERÁ receber resposta de acesso negado.
3. Respostas de erro de autenticação e autorização DEVERÃO seguir o envelope de erro existente sem incluir stack trace, senha, ID de sessão ou detalhes internos.
4. Tentativas repetidas de autenticação DEVERÃO ser limitadas para reduzir força bruta, com parâmetros configuráveis e sem revelar se a conta existe.

## Glossary

- **Solicitação pendente**: cadastro submetido que ainda não foi aprovado por administrador e não pode autenticar.
- **Nome de usuário**: identificador criado a partir do primeiro nome e último sobrenome, em minúsculas e separados por ponto, com sufixo único em caso de colisão.
- **Sessão**: contexto autenticado mantido pelo Spring Security, com duração de inatividade de 30 minutos.
- **Proprietário do dado**: usuário autenticado a quem pertence uma entidade ou manejo.
