# Anexo: exemplos, impactos e pontos em aberto

Complementa o `bugfix.md` desta spec. Nenhum código foi alterado.

## 1. Condição do defeito e propriedades

```pascal
FUNCTION isBugCondition(X)
  INPUT: X = (dia calculado, plano, histórico do plano)
  OUTPUT: boolean
  // F e F' divergem quando o dia está no plano e vale ao menos uma das condições abaixo
  RETURN X.cycleDay >= 2                                   // fórmula de I muda
      OR (X.I_novo > 0 AND X.diasDesdeReferencia < X.TR)   // recomendação passa a ser bloqueada
      OR X.cycleDayInformadoPeloCliente                    // campo deixa de existir
END FUNCTION

// Fix Checking
FOR ALL X WHERE isBugCondition(X) DO
  r ← calculate'(X)
  ASSERT r.cycleDay = data − plano.início + 1
  ASSERT (r.cycleDay = 1 AND r.I = AFDi − AFDf) OR (r.cycleDay >= 2 AND r.I = CAD×F − AFDf)
  ASSERT r.recommended = (r.I > 0 AND NOT primeiroDiaDoPrimeiroPlano AND diasDesdeReferencia >= TR)
  ASSERT NOT r.recommended AND r.I > 0 AND NOT primeiroDiaDoPrimeiroPlano
         IMPLIES r.reason = MIN_IRRIGATION_INTERVAL_NOT_REACHED AND r.operatingTime = 0
END FOR

// Preservation Checking
FOR ALL X WHERE NOT isBugCondition(X) DO   // primeiro dia do plano com TR = 1, balanços já gravados
  ASSERT F(X) = F'(X)  // ETc, CAD, AFDi, AFDf, Operating_Time e ordem das validações
END FOR
```

## 2. Definições operacionais

| Termo | Definição adotada |
|---|---|
| Primeiro dia de rega | `cycleDay = 1`. A fórmula `I = AFDi − AFDf` vale só nele. |
| Segundo dia de rega em diante | `cycleDay >= 2`. Vale `I = CAD × F − AFDf`. |
| Dia de referência | Dia de irrigação (IR > 0 no balanço corrente) mais recente, anterior à data, no mesmo plano. Sem ele, o primeiro dia do plano. |
| Dias desde a referência | `data − dia de referência`. |
| Bloqueio por frequência | `I > 0` e `dias desde a referência < TR`, fora do primeiro dia do primeiro plano. |
| Dia limite | Dia em que `dias desde a referência = TR`. Já pode recomendar. |

A IR do próprio dia não conta como referência para esse dia. Ela passa a ser referência para os dias seguintes.

## 3. Exemplos numéricos

Dados comuns: CC = 30 %, PMP = 20 %, D = 1,00 g/cm³, Z = 400 mm, logo CAD = 0,01 × 10 × 1,00 × 400 = 40 mm. F = 0,50, logo CAD × F = 20 mm. KC = 1,0 e ETP = 8 mm por dia, logo ETc = 8 mm. P = 0. Sprinkler_Rate = 5 mm/h. Plano começa em 01/04/2026 e é o primeiro da área. Valores em mm.

### 3.1 Cenário com TR = 4 e sem irrigação aplicada (IR = 0)

| Dia | cycleDay | AFDi | AFDf | I (nova fórmula) | Dias desde a referência | Recomendado | Motivo | Operating_Time |
|---|---|---|---|---|---|---|---|---|
| 01/04 | 1 | 20 | 12 | 8 (AFDi − AFDf) | 0 | não | `FIRST_DAY_OF_FIRST_CYCLE` | 0 |
| 02/04 | 2 | 12 | 4 | 16 (20 − 4) | 1 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 03/04 | 3 | 4 | −4 | 24 (20 − (−4)) | 2 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 04/04 | 4 | −4 | −12 | 32 | 3 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` | 0 |
| 05/04 | 5 | −12 | −20 | 40 | 4 | sim | nulo | 8,0000000000 h |
| 06/04 | 6 | −20 | −28 | 48 | 5 | sim | nulo | 9,6000000000 h |

O 3º dia (03/04) mostra o bloqueio pedido: I = 24 > 0, mas a frequência mínima não foi respeitada. Pela fórmula antiga, I do 2º dia seria 8 (AFDi − AFDf), e não 16. Pela suposição PA-01, o 4º dia ainda está bloqueado e a primeira recomendação é no 5º dia. Se o usuário preferir contar o 1º dia como dia 1 do intervalo (alternativa de PA-01), o 4º dia (04/04) já recomendaria, com 32 ÷ 5 = 6,4 h.

### 3.2 Cenário com TR = 4 e irrigação aplicada no 5º dia (IR = 40 em 05/04)

| Dia | cycleDay | AFDi | AFDf | I | Dias desde a referência | Recomendado | Motivo |
|---|---|---|---|---|---|---|---|
| 05/04 | 5 | −12 | 20 (−12 + 40 − 8) | 0 | 4 | não | nulo (I ≤ 0) |
| 06/04 | 6 | 20 | 12 | 8 | 1 (ref. 05/04) | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` |
| 07/04 | 7 | 12 | 4 | 16 | 2 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` |
| 08/04 | 8 | 4 | −4 | 24 | 3 | não | `MIN_IRRIGATION_INTERVAL_NOT_REACHED` |
| 09/04 | 9 | −4 | −12 | 32 | 4 | sim | nulo, Operating_Time = 6,4000000000 h |

A referência passa a ser 05/04 porque a IR é maior que zero nesse dia. A contagem recomeça.

### 3.3 Troca de plano

O plano A termina em 10/04 e o plano B começa em 11/04, com TR = 2. Em 11/04, `cycleDay = 1`, AFDi = AFDf de 10/04 (sem reaplicar CAD × F), `I = AFDi − AFDf`, dias desde a referência = 0, logo não recomenda (motivo de intervalo se I > 0). Em 12/04, `cycleDay = 2`, `I = CAD × F − AFDf` (com CAD e F do plano B) e dias desde a referência = 1, ainda bloqueado. Em 13/04 (dias = 2) já pode recomendar. A irrigação feita no plano A não conta como referência (PA-05).

### 3.4 Reprocessamento

Reprocessar a partir de 03/04 no cenário 3.1: o dia de referência de 03/04 vem da revisão corrente de 02/04 (e anteriores, no mesmo plano). Cada dia seguinte usa a nova revisão do dia anterior criada na mesma operação. Se a IR de 04/04 mudar de 0 para 20, o reprocessamento de 04/04 em diante passa a tratar 04/04 como referência, e 05/04 fica bloqueado (dias = 1). Dias anteriores à data inicial não mudam.

## 4. Decisões de contrato (propostas)

| Tema | Decisão proposta |
|---|---|
| Campo no plano | `minIrrigationIntervalDays` (inteiro 1 a 10), obrigatório em `POST` e `PUT` (o PUT substitui o recurso), presente na resposta. Tipo de domínio novo para o TR, substituindo `CycleDay`. |
| Coluna no plano | `management_plans.min_irrigation_interval_days INTEGER NOT NULL`, `CHECK (... BETWEEN 1 AND 10)`. A migração V7 adiciona a coluna com valor 1 para linhas existentes e remove o `DEFAULT` em seguida, para a API ser quem informa o valor. |
| `cycleDay` no `/calculate` | Removido do contrato e do OpenAPI. Se vier no corpo, responde 400 (PA-04). |
| Coluna `cycle_day_tr` | A V7 passa a aceitar nulo (`DROP NOT NULL`) e deixa de ser escrita. Não se faz `UPDATE` nas linhas antigas, porque o trigger de imutabilidade da V6 o recusaria. |
| Colunas novas em `daily_water_balance` | `cycle_day INTEGER NULL CHECK (cycle_day >= 1)` e `min_irrigation_interval_days INTEGER NULL CHECK (... BETWEEN 1 AND 10)`. Linhas antigas ficam com nulo. Linhas novas e novas revisões sempre preenchem as duas. |
| Resposta | `cycleDay` (inteiro, nulo em balanços antigos) e `inputs.minIrrigationIntervalDays` (nulo em balanços antigos). O campo da resposta e o OpenAPI passam a documentar que `cycleDay` é derivado. |
| Enum | `NoRecommendationReason` ganha `MIN_IRRIGATION_INTERVAL_NOT_REACHED`. O VARCHAR(50) da V6 comporta o nome (35 caracteres). |
| Versão | `METHODOLOGY_VERSION` de "1.0" para "2.0" (PA-06). |
| Entradas do calculador | `WaterBalanceInputs` troca `firstDayOfPlan` por: indicador de primeiro dia do primeiro plano, `cycleDay`, TR e dias desde a referência. O cálculo do dia de referência fica no serviço, e o calculador continua puro. |
| Origem do dia de referência | Balanços correntes do mesmo plano (campo IR já gravado no snapshot), mais os recém-criados em memória durante o reprocessamento. Exige uma consulta nova no repositório de balanços (último dia com IR > 0 no plano antes da data). |

## 5. Lista de impactos

**Domínio**
- `ManagementPlan`: campo TR, validação 1 a 10, `updateParameters` com TR.
- Novo value object do TR (`MinIrrigationInterval`) e remoção do uso de `CycleDay`.
- `WaterBalanceCalculator`: fórmula de I, regra de bloqueio, precedência dos motivos, `METHODOLOGY_VERSION`.
- `WaterBalanceInputs`, `DailyWaterBalance`, `NoRecommendationReason`.
- `DailyWaterBalanceRepository` (consulta do último dia de irrigação do plano).

**Serviço**
- `WaterBalanceService.calculate`: deixa de validar `cycleDay`, deriva o `cycleDay` do plano, calcula dias desde a referência.
- `WaterBalanceService.reprocess`: deixa de usar `old.cycleDay()`, mantém a cadeia em memória para a referência.
- `ManagementPlanService.create` e `update`, `ManagementPlanInput` e `ManagementPlanOutput`.
- `CalculateWaterBalanceInput` e `WaterBalanceOutput`.

**Persistência**
- Migração `V7__management_plan_min_irrigation_interval.sql` (colunas, CHECKs, relaxamento de `cycle_day_tr`).
- `ManagementPlanEntity`, `DailyWaterBalanceEntity`, `DailyWaterBalancePersistenceMapper` e o mapeador do plano.
- Teste de migração (`MigrationIntegrationTest`) para V7 sobre dados da V6, incluindo plano e balanço antigos.

**API e OpenAPI**
- `ManagementPlanRequest` e `ManagementPlanResponse`, `ManagementPlanDtoMapper`.
- `CalculateWaterBalanceRequest` (sem `cycleDay`), `DailyWaterBalanceResponse` e os exemplos do OpenAPI.
- `GlobalExceptionHandler` só se a rejeição de `cycleDay` exigir tratamento próprio.

**Testes existentes que mudam**
- `WaterBalanceCycleApiIntegrationTest`: o Cenário A usa `cycleDay` no corpo e esperados da fórmula antiga. Precisa de plano com TR, novos esperados e coluna `cycle_day`.
- `WaterBalanceReprocessApiIntegrationTest`: o corpo de `calculate`, a comparação de `cycle_day_tr` e a ordem das revisões.
- `WaterBalanceErrorsApiIntegrationTest`: corpo com `cycleDay`, que agora gera 400.
- Testes de propriedade do calculador: `RecommendationRulePropertyTest`, `AfdContinuityPropertyTest` (o `tr` ignorado deixa de existir), `FirstDayAfdInitialPropertyTest`, `OperatingTimePropertyTest`, `EtcCadExactnessPropertyTest`, `WaterBalanceConservationPropertyTest`, `CalculatorDeterminismPropertyTest`, `PresentationPolicyPropertyTest`, `WaterBalanceScenariosTest`, `WaterBalanceEdgeCasesTest`.
- `DailyWaterBalancePersistenceMapperTest`, `DailyWaterBalancePersistenceIntegrationTest` e `TestData` (uso de `CycleDay` e da versão "1.0").
- `ManagementPlanServiceTest`, `RangeLimitsPropertyTest` (cenários de plano) e os testes de API de plano que montam JSON sem TR.
- Novos: propriedade para a regra de bloqueio (TR de 1 a 10), cenário 3.1 e 3.2, troca de plano, reprocessamento com referência, legado (balanço V6 legível com `cycleDay` nulo).

**Documentação**
- Spec `irrigation-water-balance-module`: Glossário (TR), Requisitos 4, 7 (itens 1 e 4), 8.3, 9 (itens 1, 2 e 6), 12.1 e 13, fluxo Mermaid, DP-03 (resolvido: TR é parâmetro do plano, de 1 a 10), A-04 (substituída por esta spec), design (`CycleDay`, DTOs, diagrama de sequência, enum) e `tasks.md`.
- `README.md` (passo 4, exemplos de `cycleDay`, resposta com versão "1.0", plano com `minIrrigationIntervalDays`).
- ADR-006 (versão da metodologia) e, se o usuário quiser, um ADR novo para a regra de intervalo mínimo.

## 6. Pontos em aberto e suposições para confirmação

| Id | Ponto | Suposição adotada | Alternativa |
|---|---|---|---|
| PA-01 | De onde se conta o intervalo e se o dia limite já recomenda. | Referência = último dia com IR > 0 no plano, senão o primeiro dia do plano. Recomenda quando `dias desde a referência >= TR`. Com TR = 4 e sem irrigação, a primeira recomendação é no 5º dia. | (a) Contar o primeiro dia como dia 1 do intervalo (`cycleDay >= TR` sem irrigação, 4º dia no exemplo). (b) Contar a partir da última recomendação, o que bloqueia mesmo que o produtor não irrigue. |
| PA-02 | Significado de "primeiro dia de rega" e "segundo dia". | Primeiro = `cycleDay = 1`; a fórmula nova vale de `cycleDay >= 2`. | Contar a rega pelo primeiro dia com IR > 0, o que muda a fórmula de I conforme os dados diários. |
| PA-03 | Planos existentes sem TR. | Migrar com TR = 1 (sem restrição). | Aceitar TR nulo e responder 422 no cálculo até o usuário editar o plano. |
| PA-04 | O que fazer com `cycleDay` no corpo de `/calculate`. | Rejeitar com 400. | Ignorar sem erro (a API padrão do Spring já ignora campos desconhecidos), ou aceitar só se igual ao derivado. |
| PA-05 | Troca de plano. | `cycleDay` reinicia em 1. AFDi continua igual à AFDf do dia anterior. A referência de irrigação reinicia no início do novo plano, com o TR do novo plano. O primeiro dia de qualquer plano não recomenda. | Herdar a última irrigação do plano anterior. Reaplicar CAD × F na troca de plano (contradiz o Requisito 8.3 atual). |
| PA-06 | Versão da metodologia. | "2.0" (mudança de fórmula e de regra). | "1.1". |
| PA-07 | Leitura de balanços antigos. | `cycleDay` e TR nulos; o valor antigo de `cycle_day_tr` não é exposto, porque tinha outro significado. | Calcular `cycleDay` na leitura pelo plano gravado (a data de início do plano não muda). |
| PA-08 | Nome do campo na API. | `minIrrigationIntervalDays`, em linha com `sprinklerRateMmPerHour`. | `tr` ou `irrigationIntervalDays`. |
| PA-09 | Edição do TR com balanços gravados. | Permitida; vale só para cálculos e reprocessamentos futuros (Requisito 4.9). | Bloquear a edição se houver balanços. |
| PA-10 | Dia de irrigação e IR muito pequena. | Qualquer IR > 0 conta. | Limiar mínimo de lâmina para contar como irrigação. |
| PA-11 | Lacuna de dias entre planos. | Sem mudança: o cálculo continua exigindo todos os dias anteriores calculados a partir do primeiro plano. | Tratar separadamente na etapa de design, se houver necessidade. |

Nenhuma fórmula agronômica além das informadas foi criada. A regra de contagem do intervalo (PA-01) é a decisão com maior efeito no resultado e precisa de confirmação antes do design.
