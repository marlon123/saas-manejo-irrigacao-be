# Design

## Contexto e arquitetura

O backend usa Java 21, Spring Boot 3.3.5, Gradle Kotlin DSL, PostgreSQL e arquitetura em camadas. A autenticação deverá integrar-se a essa estrutura, mantendo Spring Security na camada de apresentação/configuração, casos de uso na aplicação, modelo de conta no domínio e persistência por JPA/Flyway.

## Componentes propostos

- `SecurityFilterChain` protegendo APIs por padrão e liberando explicitamente login, solicitação de acesso e endpoints de saúde necessários.
- Autenticação por sessão HTTP (`JSESSIONID` ou nome configurado), com timeout de inatividade de 30 minutos, invalidação no logout e regeneração de ID no login.
- `PasswordEncoder` adaptativo fornecido/configurado pelo Spring Security.
- Entidade persistente de usuário/conta com identificador único, nome completo, email normalizado, sexo, telefone, hash da senha quando aprovado, status da solicitação e timestamps de auditoria.
- Fluxo de solicitação pública pendente. Aprovação mínima por operação administrativa controlada, sem expor uma autorização administrativa geral no frontend nesta etapa. A emissão/definição de senha e canal de comunicação de aprovação precisam ser definidos antes de implementar a aprovação completa.
- Nome de usuário gerado com primeiro nome + último sobrenome, normalização de acentos e caracteres para identificador estável, minúsculas e ponto. Colisão: acrescentar sufixo numérico incremental e verificar unicidade transacionalmente; comportamento exato do sufixo deve ser confirmado antes de implementação.
- Isolamento de dados: adicionar vínculo de proprietário às áreas (raiz do agregado operacional) e derivar autorização dos recursos dependentes pelo relacionamento com a área. Toda operação deve obter o usuário do `Principal`, nunca aceitar proprietário confiável do payload. Recursos sem área direta devem resolver a área proprietária antes da operação.
- CSRF habilitado para sessão baseada em cookie. CORS restrito a origens configuradas e com suporte a credenciais apenas para origens explícitas.

## Migrações e compatibilidade

Adicionar migração Flyway para contas e solicitação de acesso, índices únicos para email normalizado e nome de usuário, e vínculo de propriedade das áreas. Como a base não contém dados que precisem ser associados, a migração pode exigir proprietário para novos registros após a inicialização da conta administrativa. Não incluir senha inicial embutida. O provisionamento de `agrofluxo_adm` deve usar segredo fornecido fora do repositório, ou um procedimento administrativo de bootstrap com troca/definição inicial segura.

## Contrato HTTP

Definir operações para login, sessão atual, solicitação pública de acesso e logout. A spec não fixa caminhos nem payloads finais antes de harmonizar o padrão REST/OpenAPI existente e o frontend. Respostas devem usar o envelope de erro atual; credenciais inválidas têm mensagem genérica. Solicitações duplicadas por email não devem permitir enumeração de contas.

## Segurança operacional

- Cookie `HttpOnly`; `Secure` em produção; `SameSite` e `Domain` configurados pelo ambiente após determinar domínios.
- CSRF token compatível com o cliente React, entregue por mecanismo explicitamente documentado.
- CORS sem `*` quando `allowCredentials=true`.
- HTTPS obrigatório em produção, sem registrar credenciais, cookies ou tokens.
- Limitação de tentativas de login e respostas uniformes para identificador inexistente/senha inválida.
- Não adicionar MFA, confirmação de email, login social ou recuperação de senha nesta primeira versão.

## Estratégia de testes

Seguir os testes JUnit 5, Mockito, jqwik, testes de integração com PostgreSQL/Testcontainers e ArchUnit já usados no projeto. Cobrir autenticação, timeout, logout, CSRF/CORS, migração, aprovação, geração e colisão do nome de usuário, respostas não autenticado/negado e isolamento entre dois usuários em todos os recursos. Rodar `test`, `integrationTest` e verificação de cobertura conforme convenções do repositório.

## Pendências para fechar antes da implementação

- Domínios/origens e HTTPS em cada ambiente, necessários para `SameSite`, CORS e CSRF.
- Fluxo de senha após aprovação: envio de convite/link para definir senha ou provisionamento administrativo; canal de email ainda não especificado.
- Procedimento e segredo de bootstrap do usuário `agrofluxo_adm`.
- Sufixo exato na colisão de nomes (proposta: `luiz.campos2`, depois `luiz.campos3`) e regra para nomes sem sobrenome identificável.
- Política de limite de tentativas e duração do bloqueio.
