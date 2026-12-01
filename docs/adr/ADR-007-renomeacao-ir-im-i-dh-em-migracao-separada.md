# ADR-007: Renomeação IR → IM e I → DH em migração separada (V8)

- **Status:** Aceito
- **Data:** 01/12/2026

## Contexto

A spec `water-balance-tr-interval-rule` mudou dois nomes do módulo de balanço hídrico, sem mudar os conceitos nem os valores:

- **IR (Irrigação Real) passou a IM (Irrigação Manual).** Continua sendo uma entrada manual, por área e data, que soma em `AFDf = AFDi + (P + IM − ETc)`.
- **I (Irrigação Ideal) passou a DH (Déficit Hídrico).** Continua sendo um resultado calculado, nunca informado. Não existe tabela nem endpoint de DH.

A mesma spec introduziu a regra do intervalo mínimo de rega, que está na migração V7. Os nomes antigos estavam em uma tabela (`applied_irrigation`), em colunas, constraints, um trigger de `updated_at`, na rota `/applied-irrigation` e nos campos das respostas. O balanço diário (`daily_water_balance`) guarda um snapshot imutável, protegido por um trigger de imutabilidade, e o Hibernate roda com `ddl-auto: validate`. O Flyway Community não tem `undo`.

## Decisão

- **Migração V8 separada da V7.** A V7 fica só com a regra do intervalo. A V8 (`V8__rename_applied_irrigation_to_manual_irrigation_and_ideal_irrigation_to_water_deficit.sql`) contém somente `RENAME`:
  - a tabela `applied_irrigation` passa a `manual_irrigation`;
  - as colunas `applied_irrigation_mm` e `irrigation_date` passam a `manual_irrigation_mm` e `manual_irrigation_date`;
  - em `daily_water_balance`, `applied_irrigation_mm` passa a `manual_irrigation_mm` e `ideal_irrigation_mm` passa a `water_deficit_mm`;
  - as constraints e o trigger de `updated_at` da tabela acompanham os nomes novos.
- **Sem `UPDATE` e sem recriar as funções do trigger de imutabilidade.** Essas funções só citam `is_current` e comparam `to_jsonb`, não citam as colunas renomeadas. Nenhuma linha é lida nem reescrita, e os balanços gravados (versão "1.0") continuam legíveis sob os nomes novos.
- **V7, V8 e o código vão no mesmo release.** Com `ddl-auto: validate`, a aplicação nova não sobe sobre o esquema antigo, e a antiga não sobe sobre o novo.
- **Sem período de convivência.** A rota `/applied-irrigation` foi removida e responde 404. Os campos antigos (`inputs.appliedIrrigationMm`, `results.idealIrrigationMm`) deixam de existir nas respostas.
- **Rollback manual.** Como o Flyway Community não tem `undo`, o README traz os scripts de `RENAME` inverso, na ordem V8 e depois V7, fora de `db/migration`.
- **Tradutor de violações de chave estrangeira.** O `ForeignKeyViolationTranslator` passa a testar `manual_irrigation` e a responder "irrigações manuais". Nenhuma constraint de `daily_water_balance` pode conter esse trecho no nome, para não acionar o ramo errado.
- **IM não conta como referência do intervalo.** Só a recomendação conta como irrigação para a regra do intervalo mínimo.

## Alternativas consideradas

- **Renomear dentro da V7.** Rejeitada: mistura dois motivos (regra e nomes) em uma migração, e a falha de qualquer parte desfaz as duas. O rollback deixaria de ser separável.
- **Manter os nomes antigos e mudar só os rótulos.** Rejeitada pelo usuário: o banco, o código e a API continuariam com nomes que contradizem o domínio.
- **Criar uma tabela nova e copiar os dados.** Rejeitada: a cópia exige `INSERT` e `UPDATE` sobre dados protegidos pelo trigger de imutabilidade, e os valores já informados correriam risco.
- **Conviver com o endpoint antigo, marcado como depreciado.** Rejeitada pelo usuário: a remoção direta evita manter dois contratos.

## Consequências

- Quebra de contrato para clientes antigos: a rota e os campos antigos não existem mais.
- Os balanços já gravados são preservados com os valores originais, sob os nomes novos. Só o reprocessamento aplica a regra do intervalo (versão "2.0").
- Cada migração tem um motivo só e pode ser revertida separadamente, a V8 antes da V7.
- O rollback é manual, com a aplicação parada e backup prévio. Há uma versão a mais no histórico do Flyway e a obrigação de entregar V7, V8 e o código juntos.
