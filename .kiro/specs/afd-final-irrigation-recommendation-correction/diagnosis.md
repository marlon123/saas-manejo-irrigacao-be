# Diagnóstico executável (Fase 1)

Levantamento feito sobre o código antes de qualquer edição (tarefas 1.1 a 1.4).

## 1. Mapa de usos (tarefa 1.1)

### Domínio (calculador puro)
| Conceito | Onde | Efeito da mudança |
|---|---|---|
| `AFDf = AFDi + (P + IM − ETc)` | `WaterBalanceCalculator.calculate` | Substituída: IM sai; clamp por Op1/Op3 introduzido |
| `DH = AFDi − AFDf` (cycleDay 1) / `CAD×F − AFDf` (cycleDay ≥ 2) | `WaterBalanceCalculator` | Preservada; muda de valor em cascata via AFDf novo |
| `recommended = DH>0 ∧ ¬firstDayOfFirstPlan ∧ daysSinceReference ≥ TR` | `WaterBalanceCalculator` | Substituída por `(TR=1 ∧ DH≥2) ∨ (TR=2 ∧ DH≥5) ∨ DH≥3×TR` |
| `blocked` (intervalo) + reasons `FIRST_DAY_OF_FIRST_CYCLE`, `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | `WaterBalanceCalculator` | Removidos; reason passa a ser sempre nulo |
| `manualIrrigation` em AFDf | `WaterBalanceInputs` | IM passa a entrar só via LA (no dia, para gravar LA) |
| `daysSinceReference` + invariante `0 ≤ dsr ≤ cycleDay−1` | `CycleContext` (compact constructor) | Removido do record e das validações |
| `previousAfdFinal` | `WaterBalanceInputs` | Mantido; join com `previousDayAppliedDepth` novo |

### Aplicação
| Conceito | Onde | Efeito |
|---|---|---|
| Referência do intervalo (`findLastRecommendedDate`, `referenceDate`, `lastRecommended` map) | `WaterBalanceService.calculate/reprocess` | Removidos: a recomendação não consulta mais |
| `buildCycleContext(plan, date, referenceDate)` | `WaterBalanceService` | Perde o parâmetro reference; só cycleDay + TR |
| LA do dia anterior | não existe | Novo carregamento: LA persistido do dia anterior no mesmo plano; 0 em `cycleDay = 1` |
| Gravação de LA | não existe | `WaterBalanceResult` + `DailyWaterBalance` + entidade ganham `appliedDepth` |

### Persistência
- `daily_water_balance` (V6): snapshot coluna a coluna; resultados `NUMERIC` sem escala; triggers de imutabilidade (só aceitam UPDATE de `is_current`).
- V7 adicionou `cycle_day`, `min_irrigation_interval_days`, **`days_since_reference`** com a constraint `chk_daily_water_balance_interval_all_or_none` (os três nulos ou os três presentes).
- `findLastRecommendedDate` usa o índice parcial `idx_daily_water_balance_plan_recommended` (V7).
- Próxima migração: **V9**.

## 2. Testes impactados (tarefa 1.2)

**Assumem a fórmula antiga de AFDf (AFDf = AFDi + P + IM − ETc, sem clamp) — reescrever:**
- `WaterBalanceConservationPropertyTest` (afirma conservação AFDf−AFDi = delta e "AFDf is never clamped" — o clamp é agora regra central).
- `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest`, `AfdContinuityPropertyTest`, `WaterBalanceArbitraries` (geradores).

**Assumem a regra antiga de recomendação (bloqueio do 1º dia / intervalo) — reescrever:**
- `RecommendationRulePropertyTest` (24 ocorrências), `WaterBalanceTrIntervalCalculatorTest` (6), `WaterBalanceTrIntervalCalculatorPropertyTest` (2), `TrIntervalPreservationPropertyTest` (49), `WaterBalanceTrIntervalServiceTest/PropertyTest`, `WaterBalanceTrIntervalBugConditionTest`, `WaterBalanceServiceTest` (6), `WaterBalanceReprocessTest` (2), `CycleContextTest` (invariante daysSinceReference).

**Dependem de infraestrutura afetada:**
- `LastRecommendedDateIntegrationTest` (método deixa de ser usado), `BackwardCompatibilityApiIntegrationTest` (descrição OpenAPI de `noRecommendationReason` permanece; valores passam a nunca ocorrer), `DailyWaterBalanceMigrationIntegrationTest` (nova coluna), `BalancePersistenceRoundTripPropertyTest` e mappers de persistência (novo campo).

## 3. Tabela numérica de fronteiras (tarefa 1.3)

Valores-base do exemplo do domínio: CC=30%, PMP=15%, D=1,3, Z=500mm → CAD = 0,01×15×1,3×500 = 97,5 mm; F=0,5 → AFDi(1º dia 1º plano) = 48,75; Op2 = 48,75.

| Cenário | P | ETP | IM | LA ant. | cycleDay | Op1 | Op3 | AFDf | DH | TR | Recomenda? | LA do dia |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1º dia, seco | 0 | 4 | 0 | 0 | 1 | 44,75 | — | 44,75 (=Op1, Op1≤AFDi) | 4 | 1 | Sim (DH≥2) | 4 (IM+DH) |
| 1º dia, chuvoso | 10 | 2 | 0 | 0 | 1 | 56,75 | — | 48,75 (=AFDi, Op1>AFDi) | 0 | 1 | Não (DH<2) | 0 |
| 1º dia, igualdade | 4 | 4 | 0 | 0 | 1 | 48,75 | — | 48,75 (Op1=AFDi→Op1) | 0 | 1 | Não | 0 |
| 2º dia, LA=4 | 0 | 3 | 0,5 | 4 | 2 | 41,75 | 45,75 | 45,75 (Op3≤Op2) | 3 | 1 | Sim (DH≥2) | 3,5 |
| 2º dia, LA grande | 0 | 1 | 0 | 20 | 2 | 47,75 | 67,75 | 48,75 (=Op2, Op3>Op2) | 0 | 2 | Não | 0 |
| Igualdade Op3=Op2 | 0 | 1 | 0 | 0 | 2 | 47,75 | 48,75 | 48,75 (Op3=Op2→Op3) | 0 | 2 | Não | 0 |
| Déficit fundo | 0 | 6 | 0 | 0 | 2 | 42,75 | 42,75 | 42,75 | 6 | 2 | Sim (DH≥5 e ≥3×TR) | 6 |
| DH=5 exato (TR=2) | 0 | 5 | 0 | 0 | 2 | 43,75 | 43,75 | 43,75 | 5 | 2 | Sim (≥ inclusivo) | 5 |
| DH=4,999 (TR=2) | 0 | 4,999 | 0 | 0 | 2 | 43,751 | 43,751 | 43,751 | 4,999 | 2 | Não (limiar 5) | 0 |
| TR=3, DH=9 | 0 | 9 | 0 | 0 | 2 | 39,75 | 39,75 | 39,75 | 9 | 3 | Sim (9 ≥ 3×3) | 9 |
| TR=3, DH=8,99 | 0 | 8,99 | 0 | 0 | 2 | 39,76 | 39,76 | 39,76 | 8,99 | 3 | Não (<9) | 0 |
| Troca de plano (cycleDay=1) | 0 | 3 | 0 | LA anterior=0 | 1 | 45,75 | — | 45,75 | 3 | 1 | Sim | 3 |

DH nos exemplos do cycleDay=1 usa `AFDi − AFDf`; do dia 2 em diante, `Op2 − AFDf` (48,75 − AFDf).

## 4. Incompatibilidades registradas (tarefa 1.4)

1. **`days_since_reference` é coluna persistida**, não só contexto: a constraint V7 `chk_daily_water_balance_interval_all_or_none` exige os três campos (cycle_day, min_irrigation_interval_days, days_since_reference) nulos ou presentes juntos. Remover `daysSinceReference` do domínio **exige migração V9** que: adiciona `applied_depth`, derruba a constraint all-or-none (mantendo cycle_day + min_irrigation_interval_days como par obrigatório) e deixa `days_since_reference` anulável/sem escrita. A coluna legada permanece para leitura histórica.
2. **LA imutável no reprocessamento**: reprocessar insere revisão nova. A revisão nova de um dia deve **copiar o `applied_depth` da revisão corrente que está sendo substituída** (o fato da irrigação), mesmo recalculando DH. Para o Op3 do dia seguinte, o LA lido é o da revisão corrente antiga (no cálculo em memória da cadeia, ler do registro antigo, não do novo).
3. **`findLastRecommendedDate` e o índice parcial `idx_daily_water_balance_plan_recommended` ficam sem uso** após a mudança (a recomendação não consulta histórico). Manter o método na porta ou removê-lo é decisão da Fase 4; o índice permanece no banco sem custo de correção.
4. **`NoRecommendationReason` deixa de ser atribuído**: o campo permanece no DTO/entidade por contrato, sempre nulo em linhas novas. Testes de API que documentam os valores (`BackwardCompatibilityApiIntegrationTest`) seguem válidos para o schema, mas cenários que exercitam os reasons serão reescritos.
5. **`WaterBalanceConservationPropertyTest` inverte de sinal**: "AFDf nunca é limitado" deixa de ser propriedade; o clamp em AFDi (dia 1) e Op2 (demais) passa a ser a regra a testar.
6. **DH muda de valor em cadeia** (depende de AFDf novo), mas a fórmula é preservada; `TrIntervalPreservationPropertyTest` (49 ocorrências) é o maior arquivo a reescrever.
7. **Snapshot de entradas**: `previousDayAppliedDepth` não é persistido como coluna própria (é derivável do balanço anterior, como `previousAfdFinal`); o que se persiste é o LA do dia (`applied_depth`), como resultado.
8. **Precisão da coluna**: IM é `NUMERIC(8,3)` e DH é `NUMERIC` sem escala; LA = IM + DH cabe em `NUMERIC(9,3)`... por coerência com os outros resultados (exatos), usar `NUMERIC` sem escala, como `afd_final_mm`.
