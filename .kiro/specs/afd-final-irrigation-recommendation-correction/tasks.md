# Tasks: Correção do AFDf e da recomendação

## Fase 0 — Confirmações (concluída)

- [x] 0.1 T → TR: `minIrrigationIntervalDays`, 1–10, dias de calendário.
- [x] 0.2 Primeiro dia do turno = `cycleDay = 1`.
- [x] 0.3 F é decimal; `Op2 = CAD × F` sem divisão por 100.
- [x] 0.4 Lâmina recomendada é o DH (terminologia; sem campo novo).
- [x] 0.5 LA = IM + DH se recomendado; Op3 usa LA persistido do dia anterior, 0 no cycleDay = 1.
- [x] 0.6 IM sai de Op1, existe só via LA.
- [x] 0.7 Bloqueio do primeiro dia removido; recomendação usa só TR e DH.
- [x] 0.8 LA persistido é imutável no reprocessamento; coluna aditiva aprovada.

## Fase 1 — Diagnóstico executável (concluída; ver diagnosis.md)

- [x] 1.1 Mapear usos de AFDf, DH, recommended, CycleContext, daysSinceReference e IM no balanço.
- [x] 1.2 Classificar testes que assumem AFDf antigo, bloqueio do primeiro dia e daysSinceReference.
- [x] 1.3 Criar tabela numérica com unidades e fronteiras (Op1/Op2/Op3, DH 2/5/3×TR).
- [x] 1.4 Registrar incompatibilidades antes de editar código (8 itens, ver diagnosis.md §4).

## Fase 2 — BE-02 (concluída no calculador)

- [x] 2.1 Implementar Op1, Op2 e Op3 com BigDecimal, sem arredondamento (LA anterior = 0 em cycleDay = 1).
- [x] 2.2 Implementar AFDf do primeiro dia e dos demais conforme requisitos.
- [x] 2.3 Calcular e expor `LA = IM + DH` quando recomendado; senão 0.
- [x] 2.4 Remover IM do caminho direto de AFDf; IM só via LA.
- [x] 2.5 Preservar a fórmula vigente de DH e adicionar teste explícito (AfdfRuleTest, 20 testes).
  - METHODOLOGY_VERSION 2.0 → 3.0.
  - Construtores de compatibilidade em WaterBalanceInputs (LA anterior = 0) e WaterBalanceResult
    (LA = 0) mantêm o restante do código compilando até a Fase 4; removê-los na Fase 5.

## Fase 3 — BE-03 (concluída no calculador; serviço na Fase 4)

- [x] 3.1 Implementar as três condições com >= inclusivos, sem bloqueio de primeiro dia.
- [x] 3.2 Usar DH como lâmina recomendada e preservar Operating_Time = DH ÷ Sprinkler_Rate.
- [x] 3.3 Motivo nulo na ausência; enum NoRecommendationReason intacto no contrato, sem atribuição.

## Fase 4 — Contexto e persistência (concluída)

- [x] 4.1 Removido `daysSinceReference` de CycleContext (record com cycleDay + TR), a referência de
      intervalo e `findLastRecommendedDate` (porta, adaptador, JPA e InMemory). Construtor de
      compatibilidade 3 args mantido durante a migração dos testes.
- [x] 4.2 Migration V9: `ADD COLUMN applied_depth` (NUMERIC, anulável, CHECK >= 0); constraint
      all-or-none substituída por `chk_daily_water_balance_cycle_context_pair` (cycle_day + TR
      pareados); `days_since_reference` sem escrita; índice parcial da consulta de referência
      removido. Validada pelo DailyWaterBalanceMigrationIntegrationTest.
- [x] 4.3 LA mapeado no domínio (WaterBalanceResult.appliedDepth), entidade (applied_depth),
      mapper (gravação + leitura, nulo legado lido como 0) e DTOs (appliedDepthMm em
      WaterBalanceOutput e DailyWaterBalanceResponse; daysSinceReference sempre nulo, contrato
      preservado para legado).
- [x] 4.4 Serviço carrega o LA do dia anterior corrente (0 no cycleDay = 1) e grava o LA do dia;
      no reprocessamento, a revisão nova copia o LA quando a revisão substituída é da metodologia
      >= 3.0 (fato da irrigação imutável) e o calcula na primeira vez quando a linha é anterior
      (LA nulo); o Op3 do dia seguinte usa o LA da revisão nova (copiado ou recém-calculado).
  - Testes do mecanismo antigo removidos (rewrite na Fase 5): LastRecommendedDateIntegrationTest,
    CycleContextTest, RecommendationRulePropertyTest, WaterBalanceTrInterval* (5 arquivos),
    TrIntervalScenario, TrIntervalBugCondition.
  - DailyWaterBalancePersistenceMapperTest atualizado (13/13); persistence integration (49s) OK.

## Fase 5 — Testes (concluída)

- [x] 5.1 Op1, Op2, Op3, LA e limites de igualdade: AfdfRuleTest (20), WaterBalanceConservationPropertyTest
      (operações, clamp, DH preservado e recomendação por TR em propriedade), WaterBalanceScenariosTest.
- [x] 5.2 Primeiro dia com recomendação (TR = 1, DH >= 2), subsequentes e troca de plano (LA anterior zerado):
      AfdfRuleTest, WaterBalanceServiceTest, WaterBalanceTrIntervalApiIntegrationTest.
- [x] 5.3 DH = 2, DH = 5, DH = 3 x TR (inclusivo) e vizinhos, TR 1, 2, 3, 4 e 10.
- [x] 5.4 IM = 0, LA = 0, negativos, zero, decimais e continuidade AFDi <- AFDf (AfdContinuityPropertyTest).
- [x] 5.5 Reprocessamento com LA imutável e leitura da coluna nova: WaterBalanceReprocessTest (3 testes novos),
      ReprocessChainEquivalencePropertyTest, WaterBalanceReprocessApiIntegrationTest e
      WaterBalanceTrIntervalApiIntegrationTest (linha anterior à V9 com LA nulo lido como 0).
- [x] 5.6 Contratos: LA aditivo (`appliedDepthMm`); `daysSinceReference` sempre nulo, mantido por compatibilidade.
  - Testes da regra antiga removidos (10 arquivos) e substituídos pelos acima.

## Fase 6 — Verificação (concluída)

- [x] 6.1 Suíte unitária e de propriedades: 818 testes, 0 falhas.
- [x] 6.2 Integração com PostgreSQL (Testcontainers): 239 testes, 0 falhas (V9 aplicada e validada).
- [x] 6.3 Escopo: única migração é a V9 (aditiva); nenhum commit feito; `.env` fora do git.
- [x] 6.4 Decisões e pendências registradas abaixo.

## Decisões tomadas durante a implementação

- METHODOLOGY_VERSION 2.0 -> 3.0. A versão decide, no reprocessamento, se o LA gravado é copiado (>= 3.0)
  ou calculado pela primeira vez (linha anterior, LA nulo).
- A V9 também adiciona `first_day_of_first_plan` (BOOLEAN anulável). Motivo: o mapper reconstruía o marcador de
  primeiro dia pelo motivo `FIRST_DAY_OF_FIRST_CYCLE`, que deixou de existir. Linhas 2.0 (coluna nula) seguem
  reconstruídas pelo motivo legado. Isto vai além da "coluna do LA" aprovada.
- Consequência do LA imutável: no reprocessamento um dia pode ficar `recommended = true` com LA = 0 (não era
  recomendado na revisão original) ou `recommended = false` com LA > 0 (era recomendado e deixou de ser).
  O Op3 do dia seguinte usa o LA gravado, não o recalculado.
- `NoRecommendationReason` segue no contrato, mas a 3.0 nunca atribui valor.
- Construtores de compatibilidade (`WaterBalanceInputs` sem LA anterior, `WaterBalanceResult` sem LA,
  `CycleContext` com 3 argumentos) continuam no código de produção; ver pendências.

## Pendências

- Remover os construtores de compatibilidade acima (hoje usados só por testes e pelo mapper) e a coluna legada
  `days_since_reference` da entidade/DTO quando o contrato puder mudar.
- O índice parcial `idx_daily_water_balance_plan_recommended` foi removido na V9 por ficar sem consulta.
