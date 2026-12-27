# Architecture Decision Records

Registro das principais decisões arquiteturais do irrigation-management-backend. Cada ADR descreve o contexto, a decisão, as alternativas consideradas e as consequências. Uma decisão revista ganha um ADR novo, que substitui o anterior; o antigo é mantido com o status "Substituído".

| ADR | Título | Status |
|---|---|---|
| [ADR-001](ADR-001-separacao-two-model.md) | Separação two-model (domínio vs persistência) | Aceito |
| [ADR-002](ADR-002-strategy-registry-motor-de-calculo.md) | Strategy + Registry para o motor de cálculo | Aceito |
| [ADR-003](ADR-003-monolito-modular.md) | Monólito modular em vez de microsserviços | Aceito |
| [ADR-004](ADR-004-problem-details-rfc-7807.md) | Problem Details (RFC 7807) para erros | Aceito |
| [ADR-005](ADR-005-testes-baseados-em-propriedades.md) | Testes baseados em propriedades com jqwik | Aceito |
| [ADR-006](ADR-006-balanco-hidrico-fora-do-motor-registrado.md) | Balanço hídrico fora do motor registrado, com revisões imutáveis e reprocessamento tudo-ou-nada | Aceito |
| [ADR-007](ADR-007-renomeacao-ir-im-i-dh-em-migracao-separada.md) | Renomeação IR → IM e I → DH em migração separada (V8) | Aceito |
| [ADR-008](ADR-008-tempo-de-irrigacao-do-pivo-por-tabela.md) | Tempo de irrigação do pivô central por tabela, com o tipo de sistema no plano de manejo (V10 e V11) | Aceito |
| [ADR-009](ADR-009-cadeia-independente-por-plano-e-plano-ativo-por-flag.md) | Cadeia independente por plano de manejo e plano ativo definido por flag (V12) | Aceito |
| [ADR-010](ADR-010-autenticacao-por-sessao-e-isolamento-por-usuario.md) | Autenticação por sessão, aprovação manual de acesso e isolamento de dados por usuário (V14 a V16) | Aceito |

Modelo usado: Título, Status, Data, Contexto, Decisão, Alternativas consideradas e Consequências.
